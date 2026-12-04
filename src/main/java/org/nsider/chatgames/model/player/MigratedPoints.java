package org.nsider.chatgames.model.player;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.nsider.inventorymanager.extras.Nonnull;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * migrated-points.yml: the 1.2.1 points and toggle of players the upgrade matched to a UUID
 * ({@code <uuid>: {name, points, toggled}}), written to the database once it is open.
 *
 * <p>Every player is written in one transaction, and the file is removed only after it commits.
 * If anything fails the transaction is rolled back and the file kept, and the plugin stays off, so
 * no points can be won before the next start tries again. Points are set, not added, so writing the
 * same file twice (a crash between the commit and the file removal) can't double them.</p>
 */
public final class MigratedPoints {

    /** One staged player's 1.2.1 values. */
    static final class Staged {
        final int points;
        final boolean toggled;

        Staged(int points, boolean toggled) {
            this.points = points;
            this.toggled = toggled;
        }
    }

    private MigratedPoints() {}

    /** {@link #apply(File, PlayerRepository, BooleanSupplier)}, never stopped. */
    public static int apply(@Nonnull File file, @Nonnull PlayerRepository repository) throws IOException, SQLException {
        return apply(file, repository, () -> false);
    }

    /**
     * Writes the staged players and removes the file. Blocks on the database: call it from the
     * player-data thread, before any player's data loads.
     *
     * @param stop checked before each player; once true, everything written so far is rolled back
     * @return how many players were written (0 if there is no file)
     * @throws IOException  if the file can't be read or removed (it is kept)
     * @throws SQLException if a row can't be written, or it was stopped; nothing was written and the file is kept
     */
    public static int apply(@Nonnull File file, @Nonnull PlayerRepository repository, @Nonnull BooleanSupplier stop)
            throws IOException, SQLException {
        if (!file.isFile()) return 0;
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        } catch (InvalidConfigurationException e) {
            throw new IOException(file.getName() + " isn't valid YAML", e);
        }
        Map<UUID, Staged> players = new LinkedHashMap<>();
        for (String key : yaml.getKeys(false)) {
            ConfigurationSection entry = yaml.getConfigurationSection(key);
            UUID uuid = parse(key);
            if (entry != null && uuid != null) {
                players.put(uuid, new Staged(entry.getInt("points"), entry.getBoolean("toggled", true)));
            }
        }
        repository.setMigrated(players, stop);
        Files.deleteIfExists(file.toPath());
        return players.size();
    }

    private static UUID parse(String key) {
        try {
            return UUID.fromString(key);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
