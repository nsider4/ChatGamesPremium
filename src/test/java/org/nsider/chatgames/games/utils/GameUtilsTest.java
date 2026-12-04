package org.nsider.chatgames.games.utils;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameUtilsTest {

    private static boolean give(String line, String winner) {
        return GameUtils.isGiveCommand(line.split(" "), winner);
    }

    @Test
    void onlyConsoleGiveLinesForTheWinnerAreItemRewards() {
        assertFalse(give("[broadcast] give thanks to everyone", "Alex"));
        assertFalse(give("[playermsg] give it a try", "Alex"));
        assertFalse(give("[playercmd] give %player% diamond 1", "Alex"));
        assertFalse(give("[consolecmd] give Steve diamond 1", "Alex"));
        assertTrue(give("[consolecmd] give %player% diamond 1", "Alex"));
        assertTrue(give("[consolecmd] give alex diamond 1", "Alex"));
    }

    @Test
    void droppedLeftoversSplitIntoStacksTheServerCanSave() {
        assertEquals(Arrays.asList(64, 64, 64, 8), GameUtils.splitAmounts(200, 64));
        assertEquals(Arrays.asList(64), GameUtils.splitAmounts(64, 64));
        assertEquals(Arrays.asList(5), GameUtils.splitAmounts(5, 64));
        assertEquals(Arrays.asList(1, 1, 1), GameUtils.splitAmounts(3, 1));
        assertEquals(Arrays.asList(16, 4), GameUtils.splitAmounts(20, 16));
    }
}
