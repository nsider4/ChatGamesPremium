package org.nsider.chatgames.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.nsider.inventorymanager.extras.Nonnull;
import org.nsider.inventorymanager.extras.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import static org.nsider.chatgames.config.YamlText.leaves;
import static org.nsider.chatgames.config.YamlText.parse;
import static org.nsider.chatgames.config.YamlText.plain;
import static org.nsider.chatgames.config.YamlText.read;
import static org.nsider.chatgames.config.YamlText.values;

/**
 * Lays the values a server owner changed in ChatGames Lite 2.0.0's files onto Premium's default
 * files, for {@link LiteImport}.
 *
 * <p>Lite's files use Premium's keys (a strict subset), so a changed value goes to the same file
 * and path. "Changed" means different from Lite 2.0.0's own default (bundled under
 * {@code legacy/lite-2.0.0/}): where the two plugins' defaults differ (the help message), Premium's
 * stays. In {@code config.yml}, {@code games.yml} and {@code messages.yml} each value is carried on
 * its own, so every Premium-only key keeps its default; in {@code words.yml} and {@code rewards.yml} a
 * changed game section replaces Premium's whole (word lists, trivia questions, rewards). A value
 * Premium has no key for is listed in {@link #notCarried}, never dropped silently.</p>
 */
final class LiteSettings {

    /** The files Lite writes, all of which Premium has. */
    static final String[] FILES = {"config.yml", "games.yml", "messages.yml", "words.yml", "rewards.yml"};
    /** Lite 2.0.0's default files, as shipped. */
    static final String STOCK = "legacy/lite-2.0.0/";
    private static final List<String> WHOLE_SECTIONS = Arrays.asList("words.yml", "rewards.yml");
    /** Settings {@link LiteImport} fills in itself: Lite only ever used SQLite, in this file and table. */
    private static final List<String> STORAGE_KEYS = Arrays.asList("Storage", "SQLite.Filename", "table_name");

    private final Function<String, InputStream> resources;
    /** Values carried, per file. */
    final Map<String, Integer> carried = new LinkedHashMap<>();
    /** Changed Lite values Premium has no place for, as "file path: why". */
    final List<String> notCarried = new ArrayList<>();
    /** Lite files that couldn't be read; nothing in them was carried. */
    final List<String> problems = new ArrayList<>();

    /**
     * @param resources opens a file shipped in Premium's jar
     */
    LiteSettings(@Nonnull Function<String, InputStream> resources) {
        this.resources = resources;
    }

    /**
     * Writes Premium's version of every file into {@code target}.
     *
     * @param database the SQLite file name (without .db) and table Lite used
     */
    void write(@Nonnull File lite, @Nonnull File target, @Nonnull String database, @Nonnull String table) throws IOException {
        for (String name : FILES) {
            String shipped = new String(read(resources, name), StandardCharsets.UTF_8);
            YamlConfiguration merged = parse(shipped, name);
            YamlConfiguration stock = parse(new String(read(resources, STOCK + name), StandardCharsets.UTF_8), name);
            YamlConfiguration changed = liteFile(lite, name);
            int count = 0;
            if (changed != null) {
                count = WHOLE_SECTIONS.contains(name) ? replaceSections(name, changed, stock, merged) : mergeValues(name, changed, stock, merged);
                if (name.equals("games.yml")) count += switchedOff(changed, stock, merged);
            }
            if (name.equals("config.yml")) {
                count += set(merged, "SQLite.Filename", database);
                count += set(merged, "table_name", table);
            }
            carried.put(name, count);
            byte[] content = count == 0 ? shipped.getBytes(StandardCharsets.UTF_8)
                    : YamlText.write(shipped, merged).getBytes(StandardCharsets.UTF_8);
            Files.write(new File(target, name).toPath(), content);
        }
    }

    /** Each value that differs from Lite's default, set at the same path. */
    private int mergeValues(String name, YamlConfiguration lite, YamlConfiguration stock, YamlConfiguration merged) {
        int count = 0;
        for (String path : leaves(lite)) {
            Object value = lite.get(path);
            boolean isDefault = stock.contains(path) && !stock.isConfigurationSection(path)
                    && Objects.equals(plain(value), plain(stock.get(path)));
            if (isDefault) continue;
            if (name.equals("config.yml") && STORAGE_KEYS.contains(path)) {
                if (path.equals("Storage") && !"SQLite".equalsIgnoreCase(String.valueOf(value).trim())) {
                    notCarried.add(name + " Storage: Lite only used SQLite, so Premium starts on SQLite with Lite's points");
                }
                continue;
            }
            if (!merged.contains(path) || merged.isConfigurationSection(path)) {
                notCarried.add(name + " " + path + ": Premium has no such setting");
                continue;
            }
            // Lite turns automatic games off with 0 or less; in Premium only -1 does (0 means back-to-back games)
            if (name.equals("config.yml") && path.equals("time_minutes") && value instanceof Number && ((Number) value).intValue() <= 0) {
                value = -1;
            }
            merged.set(path, value);
            count++;
        }
        return count;
    }

    /** Each changed top-level section (a game's words or rewards) replaces Premium's whole. */
    private int replaceSections(String name, YamlConfiguration lite, YamlConfiguration stock, YamlConfiguration merged) {
        int count = 0;
        for (String key : lite.getKeys(false)) {
            Object value = lite.get(key);
            Object original = stock.get(key);
            if (sameValue(value, original)) continue;
            if (!(value instanceof ConfigurationSection) || !merged.isConfigurationSection(key)) {
                notCarried.add(name + " " + key + ": Premium has no such section");
                continue;
            }
            merged.set(key, null);
            merged.createSection(key, toMap((ConfigurationSection) value));
            count++;
        }
        return count;
    }

    /** A game whose section or enable key is gone from Lite's games.yml was off there; it stays off. */
    private int switchedOff(YamlConfiguration lite, YamlConfiguration stock, YamlConfiguration merged) {
        int count = 0;
        for (String game : stock.getKeys(false)) {
            if (!stock.isConfigurationSection(game) || lite.contains(game + ".enable")) continue;
            if (merged.contains(game + ".enable") && merged.getBoolean(game + ".enable")) {
                merged.set(game + ".enable", false);
                count++;
            }
        }
        return count;
    }

    private static int set(YamlConfiguration merged, String path, String value) {
        if (value.equals(merged.getString(path))) return 0;
        merged.set(path, value);
        return 1;
    }

    private static boolean sameValue(Object value, Object original) {
        if (value instanceof ConfigurationSection && original instanceof ConfigurationSection) {
            return values((ConfigurationSection) value).equals(values((ConfigurationSection) original));
        }
        return !(value instanceof ConfigurationSection) && !(original instanceof ConfigurationSection)
                && Objects.equals(plain(value), plain(original));
    }

    private static Map<String, Object> toMap(ConfigurationSection section) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (String key : section.getKeys(false)) {
            Object value = section.get(key);
            map.put(key, value instanceof ConfigurationSection ? toMap((ConfigurationSection) value) : value);
        }
        return map;
    }

    /** Lite's file, or null if it is missing (Lite used its default) or broken (noted in {@link #problems}). */
    @Nullable
    private YamlConfiguration liteFile(File lite, String name) {
        File file = new File(lite, name);
        if (!file.isFile()) return null;
        try {
            return parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8), name);
        } catch (IOException e) {
            Exception cause = e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
            ConfigLoadError error = ConfigLoadError.of(name, cause);
            problems.add(name + " could not be read" + (error.hasPosition()
                    ? " (line " + error.getLine() + ", column " + error.getColumn() + ")" : "")
                    + ", so Premium's defaults are used for it. Lite's copy is still in " + file.getPath());
            return null;
        }
    }
}
