package org.nsider.chatgames.model.player;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.nsider.inventorymanager.extras.Nonnull;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.UUID;

/**
 * migrated-points.yml: the 1.2.1 points and toggle of players the upgrade matched to a UUID
 * ({@code <uuid>: {name, points, toggled}}), written to the database once it is open.
 *
 * <p>Each player is removed from the file right after their row is written, so a retry after a
 * failure only writes the players still in it and never sets back points won in between. Points
 * are set, not added, so a crash between a row and the file update can't double them either.</p>
 */
public final class MigratedPoints {

    private MigratedPoints() {}

    /**
     * Writes the staged players and removes the file. Blocks on the database: call it from the
     * player-data thread, before any player's data loads.
     *
     * @return how many players were written (0 if there is no file)
     * @throws IOException  if the file can't be read (it is kept)
     * @throws SQLException if a row can't be written (the players not yet written stay in the file)
     */
    public static int apply(@Nonnull File file, @Nonnull PlayerRepository repository) throws IOException, SQLException {
        if (!file.isFile()) return 0;
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        } catch (InvalidConfigurationException e) {
            throw new IOException(file.getName() + " isn't valid YAML", e);
        }
        int written = 0;
        for (String key : new ArrayList<>(yaml.getKeys(false))) {
            ConfigurationSection entry = yaml.getConfigurationSection(key);
            UUID uuid = parse(key);
            if (entry != null && uuid != null) {
                ChatGamesPlayer player = repository.load(uuid);
                player.setPoints(entry.getInt("points"));
                player.setToggled(entry.getBoolean("toggled", true));
                repository.save(player.snapshot());
                written++;
            }
            // Out of the file as soon as its row is written: a later retry must never set it back
            yaml.set(key, null);
            if (!yaml.getKeys(false).isEmpty()) rewrite(file, yaml);
        }
        Files.deleteIfExists(file.toPath());
        return written;
    }

    private static void rewrite(File file, YamlConfiguration yaml) throws IOException {
        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        Files.write(temp.toPath(), yaml.saveToString().getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static UUID parse(String key) {
        try {
            return UUID.fromString(key);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
