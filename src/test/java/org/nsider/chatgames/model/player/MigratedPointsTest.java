package org.nsider.chatgames.model.player;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** migrated-points.yml: the 1.2.1 points of known players, written to the database after it opens. */
class MigratedPointsTest {

    private static final UUID STEVE = UUID.fromString("8667ba71-b85a-4004-af54-457a9734eed7");
    private static final String STAGED = STEVE + ":\n  name: Steve\n  points: 5\n  toggled: false\n";

    @TempDir
    File folder;

    private PlayerRepository repository;
    private File file;

    @BeforeEach
    void open() throws SQLException {
        String url = "jdbc:sqlite:" + new File(folder, "chatgames-data.db");
        repository = new PlayerRepository(() -> DriverManager.getConnection(url), "chatgames", "chatgames_fastest_times", "chatgames_stats");
        repository.createTables();
        file = new File(folder, "migrated-points.yml");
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
    void aFailedWriteLeavesOnlyTheUnwrittenPlayers() throws Exception {
        UUID alex = UUID.fromString("00000000-0000-0000-0000-00000000000a");
        UUID ghost = UUID.fromString("00000000-0000-0000-0000-00000000000b");
        Files.write(file.toPath(), (STAGED + alex + ":\n  points: 7\n" + ghost + ":\n  points: 2\n").getBytes(StandardCharsets.UTF_8));
        String url = "jdbc:sqlite:" + new File(folder, "chatgames-data.db");
        // Steve takes a load and a save; the database fails on Alex's load
        AtomicInteger connections = new AtomicInteger();
        PlayerRepository failing = new PlayerRepository(() -> {
            if (connections.incrementAndGet() == 3) throw new SQLException("disk full");
            return DriverManager.getConnection(url);
        }, "chatgames", "chatgames_fastest_times", "chatgames_stats");

        assertThrows(SQLException.class, () -> MigratedPoints.apply(file, failing));

        assertEquals(5, repository.load(STEVE).getPoints());
        YamlConfiguration left = YamlConfiguration.loadConfiguration(file);
        assertEquals(new HashSet<>(Arrays.asList(alex.toString(), ghost.toString())), left.getKeys(false));

        // Steve wins in between; trying again must not put his 1.2.1 value back
        ChatGamesPlayer steve = repository.load(STEVE);
        steve.setPoints(9);
        repository.save(steve.snapshot());
        assertEquals(2, MigratedPoints.apply(file, repository));
        assertEquals(9, repository.load(STEVE).getPoints());
        assertEquals(7, repository.load(alex).getPoints());
        assertEquals(2, repository.load(ghost).getPoints());
        assertFalse(file.exists());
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
