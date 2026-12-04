package org.nsider.chatgames.model.player;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** migrated-points.yml: the 1.2.1 points of known players, written to the database after it opens. */
class MigratedPointsTest {

    private static final UUID STEVE = UUID.fromString("8667ba71-b85a-4004-af54-457a9734eed7");
    private static final String STAGED = STEVE + ":\n  name: Steve\n  points: 5\n  toggled: false\n";

    @TempDir
    File folder;

    private PlayerRepository repository;
    private File file;
    private String url;

    @BeforeEach
    void open() throws SQLException {
        url = "jdbc:sqlite:" + new File(folder, "chatgames-data.db");
        repository = new PlayerRepository(() -> DriverManager.getConnection(url), "chatgames", "chatgames_fastest_times", "chatgames_stats");
        repository.createTables();
        file = new File(folder, "migrated-points.yml");
    }

    private int rows() throws SQLException {
        try (Connection connection = DriverManager.getConnection(url); Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM chatgames")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private void sql(String sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection(url); Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    @Test
    void writesPointsAndToggleThenRemovesTheFile() throws Exception {
        Files.write(file.toPath(), STAGED.getBytes(StandardCharsets.UTF_8));

        assertEquals(1, MigratedPoints.apply(file, repository));

        ChatGamesPlayer steve = repository.load(STEVE);
        assertEquals(5, steve.getPoints());
        assertFalse(steve.isToggled());
        assertTrue(steve.isSoundEnabled());
        assertFalse(file.exists());
    }

    @Test
    void applyingTwiceDoesNotDoublePoints() throws Exception {
        // A crash after the writes but before the file was removed: the next start applies it again
        Files.write(file.toPath(), STAGED.getBytes(StandardCharsets.UTF_8));
        MigratedPoints.apply(file, repository);
        Files.write(file.toPath(), STAGED.getBytes(StandardCharsets.UTF_8));
        MigratedPoints.apply(file, repository);

        assertEquals(5, repository.load(STEVE).getPoints());
    }

    @Test
    void tenThousandPlayersAreWrittenInSeconds() throws Exception {
        // A busy 1.2.1 server; the old per-player file rewrite took minutes for a few thousand
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 10_000; i++) {
            text.append(new UUID(1, i)).append(":\n  name: P").append(i).append("\n  points: ").append(i + 1)
                    .append("\n  toggled: ").append(i % 2 == 0).append('\n');
        }
        Files.write(file.toPath(), text.toString().getBytes(StandardCharsets.UTF_8));

        int written = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> MigratedPoints.apply(file, repository));

        assertEquals(10_000, written);
        assertEquals(10_000, rows());
        assertEquals(10_000, repository.load(new UUID(1, 9_999)).getPoints());
        assertFalse(repository.load(new UUID(1, 1)).isToggled());
        assertFalse(file.exists());
    }

    @Test
    void aFailurePartWayChangesNothingAndKeepsTheFile() throws Exception {
        UUID alex = UUID.fromString("00000000-0000-0000-0000-00000000000a");
        UUID ghost = UUID.fromString("00000000-0000-0000-0000-00000000000b");
        ChatGamesPlayer before = repository.load(STEVE);
        before.setPoints(9);
        repository.save(before.snapshot());
        byte[] staged = (alex + ":\n  points: 7\n" + STAGED + ghost + ":\n  points: 2\n").getBytes(StandardCharsets.UTF_8);
        Files.write(file.toPath(), staged);
        // The database fails on the last player, after the first two were written
        sql("CREATE TRIGGER fail BEFORE INSERT ON chatgames WHEN NEW.UUID = '" + ghost + "' BEGIN SELECT RAISE(ABORT, 'disk full'); END");

        assertThrows(SQLException.class, () -> MigratedPoints.apply(file, repository));

        assertEquals(1, rows(), "Alex was not written");
        assertEquals(9, repository.load(STEVE).getPoints(), "Steve was set back");
        assertArrayEquals(staged, Files.readAllBytes(file.toPath()), "the file is kept as it was");

        // The plugin stays off until the next start, so trying again is safe
        sql("DROP TRIGGER fail");
        assertEquals(3, MigratedPoints.apply(file, repository));
        assertEquals(7, repository.load(alex).getPoints());
        assertEquals(5, repository.load(STEVE).getPoints());
        assertEquals(2, repository.load(ghost).getPoints());
        assertFalse(file.exists());
    }

    @Test
    void stoppingPartWayChangesNothingAndKeepsTheFile() throws Exception {
        UUID alex = UUID.fromString("00000000-0000-0000-0000-00000000000a");
        byte[] staged = (STAGED + alex + ":\n  points: 7\n").getBytes(StandardCharsets.UTF_8);
        Files.write(file.toPath(), staged);
        AtomicInteger checks = new AtomicInteger();

        // Stopped after the first player, as when the startup wait runs out
        assertThrows(SQLException.class, () -> MigratedPoints.apply(file, repository, () -> checks.incrementAndGet() > 1));

        assertEquals(0, rows());
        assertArrayEquals(staged, Files.readAllBytes(file.toPath()));
    }

    @Test
    void noFileNothingToDo() throws Exception {
        assertEquals(0, MigratedPoints.apply(file, repository));
    }

    @Test
    void aBrokenFileIsKept() throws IOException {
        Files.write(file.toPath(), "\tbroken: [".getBytes(StandardCharsets.UTF_8));
        assertThrows(IOException.class, () -> MigratedPoints.apply(file, repository));
        assertTrue(file.exists(), "kept for the next start");
    }
}
