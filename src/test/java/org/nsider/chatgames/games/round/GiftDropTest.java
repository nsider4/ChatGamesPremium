package org.nsider.chatgames.games.round;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.nsider.chatgames.api.GameType;
import org.nsider.chatgames.games.Game;
import org.nsider.chatgames.games.round.generators.GiftDropRoundGenerator;

import java.io.File;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GiftDropTest {

    private static YamlConfiguration games;
    private static YamlConfiguration messages;

    @BeforeAll
    static void load() {
        games = YamlConfiguration.loadConfiguration(new File("src/main/resources/games.yml"));
        messages = YamlConfiguration.loadConfiguration(new File("src/main/resources/messages.yml"));
    }

    private static Round round(long seed, String... args) {
        RoundContext context = new RoundContext(games.getConfigurationSection("gift_drop"), null,
                messages.getConfigurationSection("gift_drop"), new Random(seed), key -> null);
        return RoundGenerators.get(GameType.GIFT_DROP).generate(context, args);
    }

    private static GameSettings settings() {
        return new GameSettings(GameType.GIFT_DROP, games.getConfigurationSection("gift_drop"));
    }

    @Test
    void everyGiftIsAClickOnlyAnswerWithATier() {
        for (int seed = 0; seed < 200; seed++) {
            Round round = round(seed);
            int count = round.getGifts().size();
            assertTrue(count >= 3 && count <= 5, "default drops 3-5 gifts, got " + count);
            assertEquals(count, round.getComponents().size());
            assertEquals(String.valueOf(count), round.getDisplay());
            for (Map.Entry<String, String> gift : round.getGifts().entrySet()) {
                assertTrue(round.isClickAnswer(gift.getKey()));
                assertTrue(games.isConfigurationSection("gift_drop.tiers." + gift.getValue()), gift.getValue());
            }
            // Typing in chat never reaches a gift
            assertTrue(round.isClickAnswer(round.getMainAnswer()));
        }
    }

    @Test
    void theCommandChoosesHowManyWithinLimits() {
        assertEquals(6, round(1, "6").getGifts().size());
        assertEquals(8, round(1, "50").getGifts().size());
        assertEquals(2, round(1, "1").getGifts().size());
    }

    @Test
    void tiersFollowTheirChances() {
        Map<String, Integer> seen = new HashMap<>();
        for (int seed = 0; seed < 400; seed++) {
            for (String tier : round(seed).getGifts().values()) seen.merge(tier, 1, Integer::sum);
        }
        assertTrue(seen.get("common") > seen.get("rare"));
        assertTrue(seen.get("rare") > seen.get("legendary"));
        assertNotNull(seen.get("coal"));
        assertEquals(5, GiftDropRoundGenerator.points(games.getConfigurationSection("gift_drop"), "legendary"));
        assertEquals(0, GiftDropRoundGenerator.points(games.getConfigurationSection("gift_drop"), "coal"));
    }

    @Test
    void eachGiftOpensOnceAndEachPlayerOpensOne() {
        Round round = round(7, "3");
        Game game = new Game(round, settings());
        assertEquals(3, game.getMaxWinners());
        String[] keys = round.getGifts().keySet().toArray(new String[0]);
        UUID steve = UUID.randomUUID();
        UUID alex = UUID.randomUUID();

        assertEquals(1, game.openGift(steve, keys[0]).getPlace());
        assertNull(game.openGift(alex, keys[0]), "the gift is already open");
        assertNull(game.openGift(steve, keys[1]), "one gift per player");
        assertEquals(2, game.openGift(alex, keys[1]).getPlace());
        assertEquals(steve, game.openedBy(keys[0]));
        assertNull(game.openedBy(keys[2]));
        assertFalse(game.isFull());
        game.openGift(UUID.randomUUID(), keys[2]);
        assertTrue(game.isFull());
    }

    @Test
    void activeDatesWrapOverTheNewYear() {
        String season = games.getString("gift_drop.active-dates");
        assertTrue(GameSettings.isActiveOn(season, LocalDate.of(2026, 12, 15)));
        assertTrue(GameSettings.isActiveOn(season, LocalDate.of(2026, 12, 31)));
        assertTrue(GameSettings.isActiveOn(season, LocalDate.of(2027, 1, 6)));
        assertFalse(GameSettings.isActiveOn(season, LocalDate.of(2027, 1, 7)));
        assertFalse(GameSettings.isActiveOn(season, LocalDate.of(2026, 7, 1)));
        assertTrue(GameSettings.isActiveOn("10-25 to 11-01", LocalDate.of(2026, 10, 31)));
        assertFalse(GameSettings.isActiveOn("10-25 to 11-01", LocalDate.of(2026, 12, 20)));
        // No dates, or dates that can't be read, never hide a game
        assertTrue(GameSettings.isActiveOn("", LocalDate.of(2026, 7, 1)));
        assertTrue(GameSettings.isActiveOn("christmas", LocalDate.of(2026, 7, 1)));
        assertTrue(settings().isActiveOn(LocalDate.of(2026, 12, 24)));
    }
}
