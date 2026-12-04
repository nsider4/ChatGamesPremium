package org.nsider.chatgames.model.player;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Points from 1.2.1 for names this server had never seen, waiting for that name to join. */
class PendingPointsTest {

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
        PendingPoints pending = PendingPoints.load(file);

        assertNull(pending.applyOnJoin("Steve", UUID.randomUUID()));
        assertEquals(Integer.valueOf(3), pending.applyOnJoin("Ghost", UUID.randomUUID()));
        assertNull(pending.applyOnJoin("Ghost", UUID.randomUUID()), "never twice");
        assertNull(PendingPoints.load(file).applyOnJoin("Ghost", UUID.randomUUID()), "not after a restart either");

        assertEquals(Integer.valueOf(7), PendingPoints.load(file).applyOnJoin("Alex", UUID.randomUUID()));
        assertFalse(file.exists(), "removed once everyone has joined");
    }

    @Test
    void matchesNameIgnoringCase() throws IOException {
        File file = file("Ghost: 3\nghost: 2\n");
        PendingPoints pending = PendingPoints.load(file);

        assertEquals(Integer.valueOf(5), pending.applyOnJoin("GHOST", UUID.randomUUID()), "both spellings were the same account");
        assertTrue(pending.isEmpty());
        assertFalse(file.exists());
    }

    @Test
    void aMissingFileHasNothingPending() {
        PendingPoints pending = PendingPoints.load(new File(folder, "pending-points.yml"));
        assertTrue(pending.isEmpty());
        assertNull(pending.applyOnJoin("Ghost", UUID.randomUUID()));
    }
}
