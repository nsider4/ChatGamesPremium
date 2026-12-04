package org.nsider.chatgames.config;

import com.cryptomorin.xseries.XSound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.nsider.chatgames.config.YamlText.values;

/**
 * Where each changed 1.2.1 value goes in 2.0.0, and the values that changed shape on the way.
 * Collects the changes per 2.0.0 file for {@link LiteLegacyMigration} to write.
 *
 * <p>A value is only carried to a key the 2.0.0 default file has, so Lite never writes a key
 * Premium doesn't know; anything else is reported (it stays in the backup).</p>
 */
final class Legacy121Keys {

    /** The game sections 1.2.1 kept in config.yml and messages.yml. */
    static final String[] OLD_GAMES = {"unscramble", "unreverse", "reaction", "fillout", "random", "math", "variable", "trivia"};
    /** config.yml keys that keep their name and file. */
    private static final Set<String> SAME_CONFIG_KEYS = new LinkedHashSet<>(Arrays.asList("disabled-worlds", "prefix",
            "allow_starting_from_disabled", "min_players_online", "time_minutes", "use-permission-toplay"));
    /** What 1.2.1 called the round's word, per game; 2.0.0 calls them all %selection%. */
    private static final String[] OLD_SELECTION = {"%word%", "%random%", "%equation%", "%question%"};
    private static final String DEFAULT_START_SOUND = "ENTITY_PLAYER_LEVELUP";

    private final Map<String, YamlConfiguration> defaults;
    private final List<String> problems;
    private final Map<String, YamlConfiguration> changes = new HashMap<>();
    private final Map<String, Set<String>> replaced = new HashMap<>();

    /**
     * @param defaults the 2.0.0 files as shipped, by name
     * @param problems where values that can't be carried are reported
     */
    Legacy121Keys(Map<String, YamlConfiguration> defaults, List<String> problems) {
        this.defaults = defaults;
        this.problems = problems;
    }

    /** The values to write into a 2.0.0 file (empty when nothing changed). */
    YamlConfiguration changes(String target) {
        return changes.computeIfAbsent(target, k -> new YamlConfiguration());
    }

    /** Sections of a 2.0.0 file the old values replace whole instead of merging into. */
    Set<String> replaced(String target) {
        return replaced.containsKey(target) ? replaced.get(target) : Collections.<String>emptySet();
    }

    /**
     * config.yml: settings stay, game sections → games.yml, trivia → words.yml, the global time →
     * every game, playSound/sound → GameSounds.game-start.
     */
    void config(YamlConfiguration old, YamlConfiguration stock, Map<String, Object> changed) {
        boolean soundChanged = false;
        for (Map.Entry<String, Object> change : changed.entrySet()) {
            String path = change.getKey();
            Object value = change.getValue();
            String root = path.split("\\.", 2)[0];
            if (SAME_CONFIG_KEYS.contains(root)) {
                put("config.yml", path, value, "config.yml");
            } else if (path.equals("timeToGuess_seconds")) {
                YamlConfiguration games = defaults.get("games.yml");
                for (String game : games.getKeys(false)) {
                    if (games.isConfigurationSection(game)) put("games.yml", game + ".timeToGuess_seconds", value, "config.yml");
                }
            } else if (path.equals("playSound") || path.equals("sound")) {
                soundChanged = true;
            } else if (root.equals("trivia") && path.startsWith("trivia.data.")) {
                continue; // the whole set, below
            } else if (path.equals("random.length")) {
                lengthRange(value);
            } else if (path.equals("math.operators") && value instanceof List) {
                List<String> operators = new ArrayList<>();
                for (Object operator : (List<?>) value) operators.add("*".equals(String.valueOf(operator)) ? "x" : String.valueOf(operator));
                put("games.yml", path, operators, "config.yml");
            } else if (isOldGame(root)) {
                boolean title = path.endsWith(".titleMessage") || path.endsWith(".subtitleMessage");
                put("games.yml", path, title ? renameSelection(value) : value, "config.yml");
            } else {
                notCarried("config.yml", path);
            }
        }
        if (soundChanged) startSound(old);
        ConfigurationSection trivia = old.getConfigurationSection("trivia.data");
        ConfigurationSection stockTrivia = stock.getConfigurationSection("trivia.data");
        if (trivia != null && (stockTrivia == null || !values(trivia).equals(values(stockTrivia)))) trivia(trivia);
    }

    /** messages.yml: same keys; game messages get 2.0.0's placeholders. */
    void messages(Map<String, Object> changed) {
        for (Map.Entry<String, Object> change : changed.entrySet()) {
            String path = change.getKey();
            Object value = change.getValue();
            String root = path.split("\\.", 2)[0];
            if (isOldGame(root)) {
                value = renameSelection(value);
                if (path.equals(root + ".correct_message")) value = renameWinner(value);
            }
            put("messages.yml", path, value, "messages.yml");
        }
    }

    /** words.yml: the word lists keep their keys. */
    void words(Map<String, Object> changed) {
        for (Map.Entry<String, Object> change : changed.entrySet()) {
            put("words.yml", change.getKey(), change.getValue(), "words.yml");
        }
    }

    /** random.length N → lengthRange "N-N". */
    private void lengthRange(Object value) {
        int length;
        try {
            length = Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            notCarried("config.yml", "random.length");
            return;
        }
        put("games.yml", "random.lengthRange", length + "-" + length, "config.yml");
    }

    /** playSound false → no start sound; otherwise 1.2.1's sound, as XSeries names it on every version. */
    private void startSound(YamlConfiguration old) {
        String sound = old.getString("sound", "").trim();
        String start;
        if (!old.getBoolean("playSound", true) || sound.isEmpty()) {
            start = "";
        } else {
            Optional<XSound> match = xSound(sound);
            // 1.2.1 itself rewrote the default to LEVEL_UP on 1.8: still the default
            if (match.isPresent() && match.equals(xSound(DEFAULT_START_SOUND))) return;
            // Written the way 2.0.0's file writes sounds; GameSounds maps it back through XSeries on every version
            start = match.isPresent() ? "minecraft:" + match.get().name() : sound;
        }
        put("config.yml", "GameSounds.game-start", start, "config.yml");
    }

    private static Optional<XSound> xSound(String sound) {
        try {
            return XSound.of(sound);
        } catch (RuntimeException | LinkageError e) {
            // Kept as written: GameSounds looks the name up through XSeries again when it plays
            return Optional.empty();
        }
    }

    /** config.yml trivia.data.<n>.{question, answer} → words.yml trivia.data.<n>.{question, answers: [answer]}. */
    private void trivia(ConfigurationSection data) {
        YamlConfiguration words = changes("words.yml");
        int carried = 0;
        for (String id : data.getKeys(false)) {
            String question = data.getString(id + ".question");
            Object answer = data.get(id + ".answer");
            if (question == null || answer == null || answer instanceof ConfigurationSection) {
                problems.add("config.yml trivia.data." + id + " has no question or answer; it was not carried over.");
                continue;
            }
            List<String> answers = new ArrayList<>();
            if (answer instanceof List) {
                for (Object item : (List<?>) answer) answers.add(String.valueOf(item));
            } else {
                answers.add(String.valueOf(answer));
            }
            words.set("trivia.data." + id + ".question", question);
            words.set("trivia.data." + id + ".answers", answers);
            carried++;
        }
        if (carried > 0) replaced.computeIfAbsent("words.yml", k -> new LinkedHashSet<>()).add("trivia.data");
    }

    private void put(String target, String path, Object value, String source) {
        YamlConfiguration shipped = defaults.get(target);
        if (!shipped.contains(path) || shipped.isConfigurationSection(path)) {
            notCarried(source, path);
            return;
        }
        changes(target).set(path, value);
    }

    private void notCarried(String source, String path) {
        problems.add(source + " " + path + " isn't a ChatGames 2.0.0 setting, so it was not carried over.");
    }

    private static boolean isOldGame(String key) {
        return Arrays.asList(OLD_GAMES).contains(key);
    }

    private static Object renameSelection(Object value) {
        Object renamed = value;
        for (String old : OLD_SELECTION) renamed = replace(renamed, old, "%selection%");
        return renamed;
    }

    /** Only correct_message had these; %player% elsewhere (top.format) still means the player. */
    private static Object renameWinner(Object value) {
        Object renamed = replace(value, "%display_name%", "%winner_displayname_1%");
        renamed = replace(renamed, "%player%", "%winner_1%");
        return replace(renamed, "%time%", "%time_1%");
    }

    private static Object replace(Object value, String from, String to) {
        if (value instanceof String) return ((String) value).replace(from, to);
        if (value instanceof List) {
            List<Object> items = new ArrayList<>();
            for (Object item : (List<?>) value) items.add(item instanceof String ? ((String) item).replace(from, to) : item);
            return items;
        }
        return value;
    }
}
