package org.nsider.chatgames.model.player;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatGamesPlayerManagerTest {

    @TempDir
    Path folder;

    private static final Logger LOG = Logger.getLogger("ChatGamesPlayerManagerTest");

    private PlayerRepository repository;

    @BeforeEach
    void start() throws SQLException {
        String url = "jdbc:sqlite:" + folder.resolve("manager.db");
        repository = new PlayerRepository(() -> DriverManager.getConnection(url),
                "chatgames", "chatgames_fastest_times", "chatgames_stats");
        repository.createTables();
        Logger quiet = Logger.getLogger("ChatGamesPlayerManagerTest");
        quiet.setUseParentHandlers(false); // keeps the build output clean
        ChatGamesPlayerManager.initialize(quiet, repository);
    }

    @AfterEach
    void stop() {
        ChatGamesPlayerManager.shutdown();
    }

    /** Waits until everything queued on the player-data thread so far has run. */
    static void drain() throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        ChatGamesPlayerManager.runAfterSaves(done::countDown);
        assertTrue(done.await(10, TimeUnit.SECONDS));
    }

    /** Holds the player-data thread until the returned latch is counted down. */
    static CountDownLatch holdTheDataThread() {
        CountDownLatch release = new CountDownLatch(1);
        ChatGamesPlayerManager.runAfterSaves(() -> {
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        return release;
    }

    @Test
    void pointsWonWhileTheJoinLoadIsQueuedAreKept() throws Exception {
        UUID uuid = UUID.randomUUID();
        CountDownLatch release = holdTheDataThread();
        // The join's load is still queued when the win lands
        ChatGamesPlayerManager.load(uuid, id -> {});
        ChatGamesPlayerManager.modify(uuid, p -> p.addPoints(1));
        release.countDown();
        drain();

        assertEquals(1, ChatGamesPlayerManager.get(uuid).getPoints(), "the cached copy has the win");
        ChatGamesPlayerManager.unload(uuid);
        drain();
        assertEquals(1, repository.load(uuid).getPoints());
    }

    @Test
    void modifyingAnOfflinePlayerSavesThem() throws Exception {
        UUID uuid = UUID.randomUUID();

        ChatGamesPlayerManager.modify(uuid, p -> p.addPoints(3));
        drain();

        assertEquals(3, repository.load(uuid).getPoints());
        assertNull(ChatGamesPlayerManager.get(uuid), "an offline player isn't cached");
    }

    @Test
    void stagedPointsFromAnImportAreWrittenBeforeAnyoneLoads() throws Exception {
        UUID steve = UUID.randomUUID();
        File staged = folder.resolve("migrated-points.yml").toFile();
        Files.write(staged.toPath(), (steve + ":\n  name: Steve\n  points: 5\n  toggled: false\n").getBytes(StandardCharsets.UTF_8));

        assertTrue(ChatGamesPlayerManager.applyMigratedPoints(staged));

        assertEquals(5, repository.load(steve).getPoints());
        assertFalse(repository.load(steve).isToggled());
        assertFalse(staged.exists());
        assertTrue(ChatGamesPlayerManager.applyMigratedPoints(staged), "nothing staged is fine");
    }

    @Test
    void pendingPointsGoToThePlayerWhoJoinsWithThatName() throws Exception {
        UUID ghost = UUID.randomUUID();
        File file = folder.resolve("pending-points.yml").toFile();
        Files.write(file.toPath(), "Ghost: 3\n".getBytes(StandardCharsets.UTF_8));
        PendingPoints pending = PendingPoints.load(file, LOG);

        ChatGamesPlayerManager.load(ghost, id -> {});
        ChatGamesPlayerManager.givePendingPoints(() -> pending, "ghost", ghost);
        drain();
        drain(); // the points are handed out in a task of their own

        assertEquals(3, ChatGamesPlayerManager.get(ghost).getPoints());
        assertEquals(3, repository.load(ghost).getPoints(), "saved straight away");
        assertFalse(file.exists(), "given once");
    }

    @Test
    void pendingPointsSurviveAQuitRightAfterTheJoin() throws Exception {
        UUID ghost = UUID.randomUUID();
        File file = folder.resolve("pending-points.yml").toFile();
        Files.write(file.toPath(), "Ghost: 3\n".getBytes(StandardCharsets.UTF_8));
        PendingPoints pending = PendingPoints.load(file, LOG);
        ChatGamesPlayerManager.load(ghost, id -> {});
        drain();
        ChatGamesPlayerManager.get(ghost).addPoints(2);

        // They leave after their load but before the pending points are handed out
        CountDownLatch release = holdTheDataThread();
        ChatGamesPlayerManager.givePendingPoints(() -> {
            ChatGamesPlayerManager.unload(ghost);
            return pending;
        }, "Ghost", ghost);
        release.countDown();
        drain();
        drain(); // the points are handed out in a task of their own

        assertEquals(5, repository.load(ghost).getPoints(), "the quit's save doesn't overwrite them");
    }

    @Test
    void aMoveThatRunsOutOfTimeIsStoppedAndUndoneBeforeShutdownEnds() throws Exception {
        File staged = folder.resolve("migrated-points.yml").toFile();
        byte[] text = (UUID.randomUUID() + ":\n  points: 5\n" + UUID.randomUUID() + ":\n  points: 7\n").getBytes(StandardCharsets.UTF_8);
        Files.write(staged.toPath(), text);
        CountDownLatch release = new CountDownLatch(1);
        ChatGamesPlayerManager.runAfterSaves(() -> {
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        assertFalse(ChatGamesPlayerManager.applyMigratedPoints(staged, 100, TimeUnit.MILLISECONDS));
        release.countDown();
        // What onDisable does next: once it returns, nothing may touch the database any more
        ChatGamesPlayerManager.shutdown();

        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + folder.resolve("manager.db"));
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM chatgames")) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1), "nothing was written");
        }
        assertArrayEquals(text, Files.readAllBytes(staged.toPath()), "kept for the next start");
    }
}
