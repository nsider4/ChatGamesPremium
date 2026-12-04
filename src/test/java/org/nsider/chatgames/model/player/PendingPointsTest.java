package org.nsider.chatgames.model.player;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Points from 1.2.1 for names this server had never seen, waiting for that name to join. */
class PendingPointsTest {

    private static final Logger LOG = quiet("PendingPointsTest");

    private static Logger quiet(String name) {
        Logger logger = Logger.getLogger(name);
        logger.setUseParentHandlers(false); // keeps the build output clean
        return logger;
    }

    @TempDir
    File folder;

    private File file(String text) throws IOException {
        File file = new File(folder, "pending-points.yml");
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    @Test
    void appliesOnceOnJoin() throws IOException {
        File file = file("Ghost: 3\nAlex: 7\n");
        PendingPoints pending = PendingPoints.load(file, LOG);

        assertNull(pending.applyOnJoin("Steve", UUID.randomUUID()));
        assertEquals(Integer.valueOf(3), pending.applyOnJoin("Ghost", UUID.randomUUID()));
        assertNull(pending.applyOnJoin("Ghost", UUID.randomUUID()), "never twice");
        assertNull(PendingPoints.load(file, LOG).applyOnJoin("Ghost", UUID.randomUUID()), "not after a restart either");

        assertEquals(Integer.valueOf(7), PendingPoints.load(file, LOG).applyOnJoin("Alex", UUID.randomUUID()));
        assertFalse(file.exists(), "removed once everyone has joined");
    }

    @Test
    void matchesNameIgnoringCase() throws IOException {
        File file = file("Ghost: 3\nghost: 2\n");
        PendingPoints pending = PendingPoints.load(file, LOG);

        assertEquals(Integer.valueOf(5), pending.applyOnJoin("GHOST", UUID.randomUUID()), "both spellings were the same account");
        assertTrue(pending.isEmpty());
        assertFalse(file.exists());
    }

    @Test
    void aMissingFileHasNothingPending() {
        PendingPoints pending = PendingPoints.load(new File(folder, "pending-points.yml"), LOG);
        assertTrue(pending.isEmpty());
        assertNull(pending.applyOnJoin("Ghost", UUID.randomUUID()));
    }

    @Test
    void problemsAreLoggedToThePluginsLogger() throws IOException {
        Logger plugin = quiet("PendingPointsTest.plugin");
        List<LogRecord> records = new ArrayList<>();
        plugin.addHandler(new Handler() {
            @Override public void publish(LogRecord record) { records.add(record); }
            @Override public void flush() {}
            @Override public void close() {}
        });

        PendingPoints.load(file("\tbroken: ["), plugin);

        assertEquals(1, records.size());
        assertTrue(records.get(0).getMessage().startsWith("pending-points.yml could not be read"));
    }

    @Test
    void bedrockPlayersMatchWithoutTheirFloodgatePrefix() throws IOException {
        // 1.2.1 saved ".BedrockSteve" as "BedrockSteve": Bukkit drops the empty path segment
        File file = file("BedrockSteve: 4\nAlex: 2\n");
        PendingPoints pending = PendingPoints.load(file, LOG);

        assertEquals(Integer.valueOf(4), pending.applyOnJoin(".bedrocksteve", UUID.randomUUID()));
        assertEquals(Integer.valueOf(2), pending.applyOnJoin("*Alex", UUID.randomUUID()), "Floodgate's other common prefix");
        assertFalse(file.exists());
    }

    @Test
    void anExactNameWinsOverAPrefixedOne() throws IOException {
        File file = file("'*Alex': 2\nAlex: 5\n");
        PendingPoints pending = PendingPoints.load(file, LOG);

        assertEquals(Integer.valueOf(2), pending.applyOnJoin("*Alex", UUID.randomUUID()), "only the exact name, not Alex's too");
        assertNull(pending.applyOnJoin("..Alex", UUID.randomUUID()), "one prefix character at most");
        assertNull(pending.applyOnJoin("_Alex", UUID.randomUUID()), "not a Floodgate prefix");
        assertEquals(Integer.valueOf(5), pending.applyOnJoin("Alex", UUID.randomUUID()));
    }

    @Test
    void saysAtStartupHowManyAreStillWaiting() throws IOException {
        Logger plugin = quiet("PendingPointsTest.waiting");
        List<LogRecord> records = new ArrayList<>();
        plugin.addHandler(new Handler() {
            @Override public void publish(LogRecord record) { records.add(record); }
            @Override public void flush() {}
            @Override public void close() {}
        });

        PendingPoints.load(file("Ghost: 3\nAlex: 7\n"), plugin);
        PendingPoints.load(new File(folder, "missing.yml"), plugin);

        assertEquals(1, records.size(), "nothing for a missing file");
        assertEquals(Level.INFO, records.get(0).getLevel());
        assertTrue(records.get(0).getMessage().startsWith("2 players' 1.2.1 points are still waiting in pending-points.yml"),
                records.get(0).getMessage());
    }
}
