package org.nsider.chatgames.games.round;

import lombok.Getter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.nsider.chatgames.api.GameType;

import org.nsider.inventorymanager.extras.Nonnull;
import org.nsider.inventorymanager.extras.Nullable;

import java.time.LocalDate;
import java.util.Locale;

/**
 * One chat game's settings from games.yml, with a default for every value a
 * 1.9.9 file may not have. Read fresh for each round, so /chatgames reload
 * applies to the next round.
 */
@Getter
public final class GameSettings {

    /** Answers faster than this are treated as macros unless games.yml says otherwise. */
    public static final int DEFAULT_MIN_ANSWER_MILLIS = 400;

    private final GameType type;
    private final ConfigurationSection section;
    private final boolean enabled;
    /** Relative chance of being picked by the rotation. */
    private final int weight;
    private final int winners;
    /** Points per win. */
    private final int points;
    private final boolean caseSensitive;
    private final int timeSeconds;
    private final String title;
    private final String subtitle;
    /** Answers quicker than this (after the round starts) are rejected; 0 turns the check off. */
    private final int minAnswerMillis;
    private final boolean hintsEnabled;
    /** Percentage of the time limit after which the first hint appears. */
    private final int hintsAfterPercent;
    private final int hintsMax;
    private final boolean countdownEnabled;
    /** The action bar countdown shows during the last N seconds; 0 means the whole round. */
    private final int countdownLastSeconds;
    /** {@code active-dates}, e.g. "12-15 to 01-06": the rotation only picks the game between them. Empty for all year. */
    private final String activeDates;

    public GameSettings(@Nonnull GameType type, @Nullable ConfigurationSection section) {
        this.type = type;
        this.section = section != null ? section : new MemoryConfiguration();
        ConfigurationSection s = this.section;
        this.enabled = s.getBoolean("enable", false);
        this.weight = Math.max(0, s.getInt("weight", 1));
        this.winners = Math.max(1, s.getInt("winners", 1));
        this.points = Math.max(0, s.getInt("points", 1));
        this.caseSensitive = s.getBoolean("case-sensitive", false);
        this.timeSeconds = Math.max(1, s.getInt("timeToGuess_seconds", 20));
        this.title = s.getString("titleMessage", "");
        this.subtitle = s.getString("subtitleMessage", "");
        this.minAnswerMillis = Math.max(0, s.getInt("min-answer-ms", DEFAULT_MIN_ANSWER_MILLIS));
        this.hintsEnabled = s.getBoolean("hints.enable", false);
        this.hintsAfterPercent = Math.max(1, Math.min(99, s.getInt("hints.after-percent", 50)));
        this.hintsMax = Math.max(0, Math.min(Hints.PREPARED, s.getInt("hints.max", 1)));
        this.countdownEnabled = s.getBoolean("countdown.enable", false);
        this.countdownLastSeconds = Math.max(0, s.getInt("countdown.last-seconds", 10));
        this.activeDates = s.getString("active-dates", "").trim();
    }

    /**
     * @return true if the rotation may pick the game on this day: always without {@code active-dates}
     *         or with one that can't be read, otherwise between its two dates (both included)
     */
    public boolean isActiveOn(@Nonnull LocalDate day) {
        return isActiveOn(activeDates, day);
    }

    /**
     * @param dates "MM-DD to MM-DD"; a range that ends before it starts runs over the new year
     */
    public static boolean isActiveOn(@Nullable String dates, @Nonnull LocalDate day) {
        int[] range = parseDates(dates);
        if (range == null) return true;
        int today = day.getMonthValue() * 100 + day.getDayOfMonth();
        return range[0] <= range[1] ? today >= range[0] && today <= range[1] : today >= range[0] || today <= range[1];
    }

    /** @return {start, end} as MMDD numbers, or null if empty or not in the "MM-DD to MM-DD" form */
    @Nullable
    public static int[] parseDates(@Nullable String dates) {
        if (dates == null) return null;
        String[] parts = dates.trim().toLowerCase(Locale.ROOT).split("\\s+to\\s+");
        if (parts.length != 2) return null;
        int start = monthDay(parts[0]);
        int end = monthDay(parts[1]);
        return start < 0 || end < 0 ? null : new int[]{start, end};
    }

    private static int monthDay(String text) {
        String[] parts = text.trim().split("[-/]");
        if (parts.length != 2) return -1;
        try {
            int month = Integer.parseInt(parts[0].trim());
            int day = Integer.parseInt(parts[1].trim());
            if (month < 1 || month > 12 || day < 1 || day > 31) return -1;
            return month * 100 + day;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * When each hint shows, in ticks after the round starts. The first comes at
     * after-percent of the time limit; the rest are spread evenly over what remains.
     */
    public long[] hintDelaysTicks(int available) {
        int count = Math.min(hintsMax, available);
        long total = timeSeconds * 20L;
        long[] delays = new long[Math.max(0, count)];
        for (int i = 0; i < delays.length; i++) {
            double percent = hintsAfterPercent + (100.0 - hintsAfterPercent) * i / count;
            delays[i] = Math.max(1L, (long) (total * percent / 100.0));
        }
        return delays;
    }
}
