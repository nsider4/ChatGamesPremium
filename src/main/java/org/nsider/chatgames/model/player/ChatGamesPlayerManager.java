package org.nsider.chatgames.model.player;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.nsider.chatgames.ChatGames;
import org.nsider.chatgames.utils.gameplay.MilestoneUtils;
import org.nsider.inventorymanager.extras.Nonnull;
import org.nsider.inventorymanager.extras.Nullable;

import java.io.File;
import java.io.IOException;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Keeps online players' data in memory and moves it to and from the database.
 *
 * <p>Game code reads and changes {@link ChatGamesPlayer} objects only; it never
 * waits on the database. All database work for players runs on one dedicated
 * thread, in submission order. That ordering is what makes a quick
 * leave-and-rejoin safe: the save from the quit always finishes before the load
 * from the join starts.</p>
 */
public final class ChatGamesPlayerManager {

    private static final Map<UUID, ChatGamesPlayer> cache = new ConcurrentHashMap<>();
    // Who is online as far as join/quit have told us; Bukkit's own player list isn't safe to read off the main thread
    private static final Set<UUID> online = ConcurrentHashMap.newKeySet();
    private static Logger logger;
    private static PlayerRepository repository;
    private static ExecutorService io;

    private ChatGamesPlayerManager() {}

    public static void initialize(@Nonnull ChatGames instance, @Nonnull PlayerRepository playerRepository) {
        initialize(instance.getLogger(), playerRepository);
    }

    /** Without a plugin, for tests. */
    static void initialize(@Nonnull Logger pluginLogger, @Nonnull PlayerRepository playerRepository) {
        logger = pluginLogger;
        repository = playerRepository;
        io = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "ChatGames-PlayerData");
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * @return the player's data, or null if they are offline or still loading
     */
    @Nullable
    public static ChatGamesPlayer get(UUID uuid) {
        return cache.get(uuid);
    }

    public static boolean isLoaded(UUID uuid) {
        return cache.containsKey(uuid);
    }

    /**
     * Loads a player who just joined. Their data appears in {@link #get} a moment later.
     */
    public static void load(@Nonnull OfflinePlayer player) {
        // Milestones reached while offline (points given by an admin)
        load(player.getUniqueId(), MilestoneUtils::payPendingLater);
    }

    /**
     * @param loaded runs on the player-data thread once the player is cached and still online
     */
    static void load(@Nonnull UUID uuid, @Nonnull Consumer<UUID> loaded) {
        online.add(uuid);
        io.execute(() -> {
            try {
                ChatGamesPlayer data = repository.load(uuid);
                // They may have left while this was loading; their quit already ran, so don't cache them
                if (!online.contains(uuid)) return;
                cache.put(uuid, data);
                // A quit landing between the check and the put found nothing to unload: undo it here
                if (!online.contains(uuid)) {
                    if (cache.remove(uuid, data)) save(data);
                    return;
                }
                loaded.accept(uuid);
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "Could not load ChatGames data for " + uuid, e);
            }
        });
    }

    /**
     * Loads everyone already online, for when the plugin is enabled or reloaded mid-game.
     */
    public static void loadOnlinePlayers() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            load(player);
        }
    }

    /**
     * Saves and forgets a player who left.
     */
    public static void unload(@Nonnull OfflinePlayer player) {
        unload(player.getUniqueId());
    }

    static void unload(@Nonnull UUID uuid) {
        online.remove(uuid);
        ChatGamesPlayer data = cache.remove(uuid);
        if (data != null) {
            save(data);
        }
    }

    /**
     * Queues a save of whatever changed. A player with no changes since their last save is skipped,
     * so the autosave and each leaderboard read only write the players who played.
     */
    public static void save(@Nonnull ChatGamesPlayer data) {
        ChatGamesPlayer.Snapshot snapshot = data.snapshot();
        if (!snapshot.changed) return;
        io.execute(() -> write(data, snapshot));
    }

    /**
     * Saves every cached player in the background. Used by the periodic autosave.
     */
    public static void saveAll() {
        for (ChatGamesPlayer data : cache.values()) {
            save(data);
        }
    }

    /**
     * Saves everyone, waits for every queued save to finish and stops the data thread.
     * Only for shutdown.
     */
    public static void shutdown() {
        if (io == null) return;
        saveAll();
        cache.clear();
        online.clear();
        io.shutdown();
        try {
            if (!io.awaitTermination(30, TimeUnit.SECONDS)) {
                logger.severe("Timed out saving player data; some recent changes may be lost.");
                io.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Runs a task on the player-data thread after every save queued so far, e.g. a
     * leaderboard query that must see the latest points.
     */
    public static void runAfterSaves(@Nonnull Runnable task) {
        io.execute(() -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                logger.log(Level.SEVERE, "A ChatGames data task failed", e);
            }
        });
    }

    /**
     * Reads the players with the highest value of a stat, after saving everyone so the
     * online players' latest values count. The callback runs on the player-data thread,
     * with an empty list if the query failed.
     */
    public static void topStat(@Nonnull String stat, int limit, @Nonnull Consumer<List<Map.Entry<UUID, Long>>> callback) {
        saveAll();
        io.execute(() -> {
            List<Map.Entry<UUID, Long>> rows;
            try {
                rows = repository.topStat(stat, limit);
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "Could not read the " + stat + " leaderboard", e);
                rows = Collections.emptyList();
            }
            callback.accept(rows);
        });
    }

    /**
     * Reads a player who may be offline, from the cache if they are online.
     * The callback runs on the player-data thread, with null if loading failed.
     */
    public static void loadOffline(@Nonnull UUID uuid, @Nonnull Consumer<ChatGamesPlayer> callback) {
        ChatGamesPlayer cached = cache.get(uuid);
        if (cached != null) {
            callback.accept(cached);
            return;
        }
        io.execute(() -> {
            try {
                callback.accept(repository.load(uuid));
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "Could not load ChatGames data for " + uuid, e);
                callback.accept(null);
            }
        });
    }

    /**
     * Changes a player who may be offline: the change is applied to their cached
     * data if online, otherwise loaded, changed and saved straight back.
     */
    public static void modify(@Nonnull UUID uuid, @Nonnull Consumer<ChatGamesPlayer> change) {
        ChatGamesPlayer cached = cache.get(uuid);
        if (cached != null) {
            change.accept(cached);
            return;
        }
        io.execute(() -> {
            try {
                // Their join load may have finished while this waited in the queue; changing a second
                // copy would be overwritten by the cached one's next save
                ChatGamesPlayer nowCached = cache.get(uuid);
                if (nowCached != null) {
                    change.accept(nowCached);
                    return;
                }
                ChatGamesPlayer data = repository.load(uuid);
                change.accept(data);
                repository.save(data.snapshot());
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "Could not update ChatGames data for " + uuid, e);
            }
        });
    }

    /** How long startup waits for the 1.2.1 points; ten thousand players take about a second. */
    private static final long MIGRATED_POINTS_WAIT_MINUTES = 10;

    /**
     * Writes the players a ChatGames Lite 1.2.1 import staged in migrated-points.yml, on the
     * player-data thread, and waits for it: it runs once at startup, before any player loads, so no
     * cached copy can overwrite them. Works on whichever database is open.
     *
     * @return false if they couldn't be written; nothing was changed and the file is kept, and the
     *         caller must not start the games (points won meanwhile would be overwritten on the next try)
     */
    public static boolean applyMigratedPoints(@Nonnull File file) {
        return applyMigratedPoints(file, MIGRATED_POINTS_WAIT_MINUTES, TimeUnit.MINUTES);
    }

    static boolean applyMigratedPoints(@Nonnull File file, long wait, @Nonnull TimeUnit unit) {
        CompletableFuture<Boolean> done = new CompletableFuture<>();
        // Set when the wait runs out: the write then rolls back instead of running on after the plugin is off
        AtomicBoolean stop = new AtomicBoolean();
        io.execute(() -> {
            if (!file.isFile()) {
                done.complete(true);
                return;
            }
            try {
                int written = MigratedPoints.apply(file, repository, stop::get);
                logger.info("Moved the ChatGames Lite 1.2.1 points of " + written + " players into the database.");
                done.complete(true);
            } catch (IOException | SQLException | RuntimeException e) {
                if (!stop.get()) {
                    logger.log(Level.SEVERE, "Could not move the ChatGames Lite 1.2.1 points in " + file.getPath() + " into the database."
                            + " Nothing was changed and the file is kept, so the next start tries again.", e);
                }
                done.complete(false);
            }
        });
        try {
            return done.get(wait, unit);
        } catch (InterruptedException e) {
            stop.set(true);
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | TimeoutException e) {
            stop.set(true);
            logger.severe("Moving the ChatGames Lite 1.2.1 points in " + file.getPath() + " into the database took longer than "
                    + wait + " " + unit.toString().toLowerCase(Locale.ROOT) + ", so it was stopped and undone: nothing was"
                    + " changed and the file is kept. Restart the server to try again.");
            return false;
        }
    }

    /**
     * Gives a player who just joined the ChatGames Lite 1.2.1 points waiting for their name, if any.
     * Runs after their join load, on the player-data thread.
     *
     * @param pending read on that thread, since it may still be loading when they join
     */
    public static void givePendingPoints(@Nonnull Supplier<PendingPoints> pending, @Nonnull String name, @Nonnull UUID uuid) {
        io.execute(() -> {
            PendingPoints waiting = pending.get();
            if (waiting == null || waiting.isEmpty()) return;
            Integer points = waiting.applyOnJoin(name, uuid);
            if (points == null) return;
            // Queued again rather than run here: if they already left, the save from their quit is
            // queued behind this task and would overwrite points added to the stored row now
            io.execute(() -> {
                try {
                    ChatGamesPlayer data = cache.get(uuid);
                    if (data != null) {
                        data.addPoints(points);
                        write(data, data.snapshot());
                    } else {
                        data = repository.load(uuid);
                        data.addPoints(points);
                        repository.save(data.snapshot());
                    }
                    logger.info("Gave " + name + " their " + points + " points from ChatGames Lite 1.2.1.");
                } catch (SQLException e) {
                    logger.log(Level.SEVERE, "Could not give " + name + " (" + uuid + ") their " + points
                            + " points from ChatGames Lite 1.2.1; they are no longer pending, so add them by hand.", e);
                }
            });
        });
    }

    /**
     * Deletes all of a player's data. If they are online they start over from zero.
     *
     * @return completes with true if the player had data
     */
    public static CompletableFuture<Boolean> delete(@Nonnull UUID uuid) {
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        io.execute(() -> {
            try {
                boolean existed = repository.delete(uuid);
                if (cache.containsKey(uuid)) {
                    cache.put(uuid, repository.load(uuid));
                }
                result.complete(existed);
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "Could not delete ChatGames data for " + uuid, e);
                result.completeExceptionally(e);
            }
        });
        return result;
    }

    private static void write(ChatGamesPlayer data, ChatGamesPlayer.Snapshot snapshot) {
        try {
            repository.save(snapshot);
        } catch (SQLException e) {
            data.restoreDirty(snapshot);
            logger.log(Level.SEVERE, "Could not save ChatGames data for " + data.getUuid(), e);
        }
    }
}
