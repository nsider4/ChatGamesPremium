package org.nsider.chatgames.model.player;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.nsider.inventorymanager.extras.Nonnull;
import org.nsider.inventorymanager.extras.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * pending-points.yml: 1.2.1 points ({@code <name>: <points>}) for names the server had no player
 * for when it upgraded. They go to the first player who joins with that name, ignoring case, and
 * are then removed from the file, so they are never given twice.
 *
 * <p>Reads and writes the file: call it from the player-data thread only.</p>
 */
public final class PendingPoints {

    private final File file;
    private final Map<String, Integer> points;
    private final Logger logger;

    private PendingPoints(File file, Map<String, Integer> points, Logger logger) {
        this.file = file;
        this.points = points;
        this.logger = logger;
    }

    /**
     * Reads the file; a missing file has nothing pending, a broken one is left alone and logged.
     *
     * @param logger the plugin's logger, for a file that can't be read or updated
     */
    @Nonnull
    public static PendingPoints load(@Nonnull File file, @Nonnull Logger logger) {
        Map<String, Integer> points = new LinkedHashMap<>();
        if (file.isFile()) {
            YamlConfiguration yaml = new YamlConfiguration();
            try {
                yaml.loadFromString(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
                for (String name : yaml.getKeys(false)) {
                    if (yaml.getInt(name) > 0) points.put(name, yaml.getInt(name));
                }
            } catch (IOException | InvalidConfigurationException e) {
                logger.log(Level.SEVERE, file.getName() + " could not be read; its points stay there until it is fixed.", e);
                return new PendingPoints(null, points, logger);
            }
        }
        return new PendingPoints(file, points, logger);
    }

    public synchronized boolean isEmpty() {
        return points.isEmpty();
    }

    /**
     * Takes the points waiting for this name (every spelling of it that differs only in case) and
     * removes them from the file before returning them.
     *
     * @param uuid the player who joined, for the log if the file can't be updated
     * @return the points to add, or null if none are waiting or the file couldn't be updated
     */
    @Nullable
    public synchronized Integer applyOnJoin(@Nonnull String name, @Nonnull UUID uuid) {
        if (file == null || points.isEmpty()) return null;
        Map<String, Integer> remaining = new LinkedHashMap<>(points);
        int total = 0;
        boolean found = false;
        for (String pendingName : points.keySet()) {
            if (pendingName.equalsIgnoreCase(name)) {
                total += remaining.remove(pendingName);
                found = true;
            }
        }
        if (!found) return null;
        try {
            // Saved before the points are handed out: a crash may lose them, but they are never given twice
            save(remaining);
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Could not update " + file.getName() + "; the 1.2.1 points of " + name + " (" + uuid + ") stay pending.", e);
            return null;
        }
        points.clear();
        points.putAll(remaining);
        return total;
    }

    private void save(Map<String, Integer> remaining) throws IOException {
        if (remaining.isEmpty()) {
            Files.deleteIfExists(file.toPath());
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<String, Integer> entry : remaining.entrySet()) yaml.set(entry.getKey(), entry.getValue());
        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        Files.write(temp.toPath(), yaml.saveToString().getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
