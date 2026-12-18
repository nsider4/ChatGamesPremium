package org.nsider.chatgames.games.round.generators;

import org.bukkit.configuration.ConfigurationSection;
import org.nsider.chatgames.api.GameType;
import org.nsider.chatgames.games.round.Round;
import org.nsider.chatgames.games.round.RoundContext;
import org.nsider.chatgames.games.round.RoundGenerator;
import org.nsider.inventorymanager.extras.Nonnull;
import org.nsider.inventorymanager.extras.Nullable;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Gift Drop: several clickable gifts drop at once, and each hides a tier drawn by its chance
 * in games.yml ({@code tiers.<tier>.chance}). Each gift's key is an answer reached only by
 * clicking it. Arg: how many gifts to drop.
 */
public final class GiftDropRoundGenerator implements RoundGenerator {

    /** The placeholder in the announcement that the gifts replace, side by side. */
    public static final String PLACEHOLDER = "%gifts%";
    /** Fewer and Gift Drop is just Clickable; more and the gifts no longer fit on one chat line. */
    static final int MIN_GIFTS = 2;
    static final int MAX_GIFTS = 8;
    private static final Map<String, Integer> DEFAULT_TIERS = new LinkedHashMap<>();

    static {
        DEFAULT_TIERS.put("common", 60);
        DEFAULT_TIERS.put("rare", 25);
        DEFAULT_TIERS.put("legendary", 5);
        DEFAULT_TIERS.put("coal", 10);
    }

    @Override
    public Round generate(@Nonnull RoundContext context, @Nonnull String[] args) {
        ConfigurationSection settings = context.getSettings();
        int[] range = SimpleRoundGenerators.parseRange(settings.getString("gifts", "3-5"), 3, 5);
        if (args.length > 0) {
            Integer count = SimpleRoundGenerators.parseInt(args[0]);
            if (count != null) range = new int[]{count, count};
        }
        int count = clamp(context.between(range[0], range[1]));
        Map<String, Integer> tiers = tierChances(settings);
        String text = context.getMessages().getString("giftText", "&c&l[&a&lGift&c&l]");
        String hover = context.getMessages().getString("hoverText", "&7Something rattles inside... &eClick to open it!");

        String characters = SimpleRoundGenerators.characters("ALPHANUMERIC", "");
        String first = SimpleRoundGenerators.randomString(characters, 12, context.getRandom());
        Round.Builder round = Round.builder(GameType.GIFT_DROP, first);
        for (int i = 0; i < count; i++) {
            String key = i == 0 ? first : SimpleRoundGenerators.randomString(characters, 12, context.getRandom());
            round.gift(key, pick(tiers, context.getRandom()), new Round.ComponentSpec(PLACEHOLDER, text, hover, "/chatgames " + key));
        }
        return round.display(String.valueOf(count)).placeholder("%gift_count%", count).build();
    }

    private static int clamp(int count) {
        return Math.max(MIN_GIFTS, Math.min(MAX_GIFTS, count));
    }

    /**
     * @return each tier's chance from {@code tiers}, or the defaults if none has a chance above 0
     */
    @Nonnull
    static Map<String, Integer> tierChances(@Nonnull ConfigurationSection settings) {
        Map<String, Integer> tiers = new LinkedHashMap<>();
        ConfigurationSection section = settings.getConfigurationSection("tiers");
        if (section != null) {
            for (String tier : section.getKeys(false)) {
                int chance = section.getInt(tier + ".chance", 0);
                if (chance > 0) tiers.put(tier.toLowerCase(Locale.ROOT), chance);
            }
        }
        return tiers.isEmpty() ? DEFAULT_TIERS : tiers;
    }

    /** @return the points for opening a gift of this tier ({@code tiers.<tier>.points}, default 1) */
    public static int points(@Nullable ConfigurationSection settings, @Nonnull String tier) {
        if (settings == null) return 1;
        ConfigurationSection section = settings.getConfigurationSection("tiers");
        if (section == null) return 1;
        for (String key : section.getKeys(false)) {
            if (key.equalsIgnoreCase(tier)) return Math.max(0, section.getInt(key + ".points", 1));
        }
        return 1;
    }

    static String pick(Map<String, Integer> tiers, Random random) {
        int total = 0;
        for (int chance : tiers.values()) total += Math.min(1_000_000, chance);
        int roll = random.nextInt(total);
        for (Map.Entry<String, Integer> tier : tiers.entrySet()) {
            roll -= Math.min(1_000_000, tier.getValue());
            if (roll < 0) return tier.getKey();
        }
        return tiers.keySet().iterator().next();
    }
}
