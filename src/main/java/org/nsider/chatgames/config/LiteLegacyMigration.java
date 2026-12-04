package org.nsider.chatgames.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.nsider.inventorymanager.extras.Nonnull;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Logger;
import java.util.regex.Pattern;

import static org.nsider.chatgames.config.YamlText.leaves;
import static org.nsider.chatgames.config.YamlText.parse;
import static org.nsider.chatgames.config.YamlText.plain;
import static org.nsider.chatgames.config.YamlText.read;
import static org.nsider.chatgames.config.YamlText.values;

/**
 * Turns a ChatGames Lite 1.2.1 data folder into a 2.0.0 one, before any file is loaded.
 *
 * <p>Copied from ChatGames Lite 2.0.0. In Premium, {@link LiteImport} runs it on a temporary copy of
 * the Lite folder, with Lite 2.0.0's default files (legacy/lite-2.0.0/) as "2.0.0", and then
 * imports the result; the Lite folder itself is never changed.</p>
 *
 * <p>Only values the owner changed from 1.2.1's own defaults (bundled under {@code legacy/1.2.1/})
 * are carried, each to its 2.0.0 file and key ({@link Legacy121Keys}); everything else comes from
 * the 2.0.0 defaults, and a file with nothing to carry is written exactly as shipped. Points move
 * from names in {@code pointsdata.yml} to UUIDs: known players are staged in
 * {@code migrated-points.yml} (written to the database once it opens), unknown names wait in
 * {@code pending-points.yml} until they join.</p>
 *
 * <p>Crash safety: every old file is copied to {@code backups/1.2.1-<date>/} first (into a
 * {@code .partial} folder, renamed when complete), then {@link #MARKER} names that backup. While the
 * marker exists every step reads from the backup and rewrites its output whole, so a run cut short
 * anywhere is simply run again. games.yml, whose presence means "upgraded", is written last and the
 * marker removed after it.</p>
 */
public final class LiteLegacyMigration {

    public static final String MIGRATED_POINTS = "migrated-points.yml";
    public static final String PENDING_POINTS = "pending-points.yml";
    /** Present while a migration is under way; holds the backup folder's name. */
    static final String MARKER = ".upgrading-from-1.2.1";

    /**
     * 1.2.1 declared no permissions, so chatgames.play was op-only and use-permission-toplay: true
     * kept games for the players given it. It is now granted to everyone by default.
     */
    static final String PLAY_PERMISSION_NOW_OPEN = "use-permission-toplay is true, so only players with chatgames.play"
            + " can play. In 1.2.1 that permission was only for operators unless you gave it out; now every player has it"
            + " by default, so everyone can play. To keep games for the players you chose, take it from everyone and give"
            + " it to the groups that should play, e.g. with LuckPerms: lp group default permission set chatgames.play false";

    private static final String LEGACY = "legacy/1.2.1/";
    private static final String[] OLD_FILES = {"config.yml", "messages.yml", "words.yml", "rewards.yml", "pointsdata.yml"};
    /** Written in this order: games.yml last, since it marks the folder as upgraded. */
    private static final String[] TARGETS = {"config.yml", "messages.yml", "words.yml", "rewards.yml", "games.yml"};

    private LiteLegacyMigration() {}

    /** What happened, for the log. */
    public static final class Result {
        /** Changed values carried over, per 2.0.0 file. */
        public final Map<String, Integer> carried = new LinkedHashMap<>();
        public int playersMoved;
        public int playersPending;
        public File backup;
        /** What couldn't be carried and why (the originals are in the backup), and what now works differently. */
        public final List<String> problems = new ArrayList<>();

        /** Writes the outcome to the console: each problem as a warning, then a one-line summary. */
        public void log(@Nonnull Logger logger) {
            for (String problem : problems) logger.warning("1.2.1 upgrade: " + problem);
            StringBuilder files = new StringBuilder();
            for (Map.Entry<String, Integer> file : carried.entrySet()) {
                files.append(files.length() == 0 ? "" : ", ").append(file.getKey()).append(' ').append(file.getValue());
            }
            logger.info("Upgraded from 1.2.1. Changed values carried: " + files + ". Players moved: " + playersMoved
                    + ", pending until they join: " + playersPending + ". Old files: " + backup.getPath());
        }
    }

    /**
     * @return whether the folder holds a 1.2.1 setup (no games.yml, and pointsdata.yml or game
     *         sections in config.yml), or a migration that was cut short
     */
    public static boolean isNeeded(@Nonnull File folder) {
        if (new File(folder, MARKER).exists()) return true;
        if (new File(folder, "games.yml").exists()) return false;
        if (new File(folder, "pointsdata.yml").exists()) return true;
        File config = new File(folder, "config.yml");
        if (!config.isFile()) return false;
        try {
            String text = new String(Files.readAllBytes(config.toPath()), StandardCharsets.UTF_8);
            try {
                YamlConfiguration yaml = parse(text, "config.yml");
                for (String game : Legacy121Keys.OLD_GAMES) {
                    if (yaml.isConfigurationSection(game)) return true;
                }
                return false;
            } catch (IOException broken) {
                // A hand-edited 1.2.1 config that no longer parses still has its game keys at the top level
                for (String game : Legacy121Keys.OLD_GAMES) {
                    if (Pattern.compile("(?m)^" + game + ":\\s*(#.*)?$").matcher(text).find()) return true;
                }
                return false;
            }
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Rewrites a 1.2.1 folder. Call only when {@link #isNeeded} is true. A file that can't be read
     * is noted in {@link Result#problems} and replaced by the 2.0.0 default; the rest carries on.
     *
     * @param resources   opens a file shipped in the jar ("games.yml", "legacy/1.2.1/config.yml"...)
     * @param knownPlayer the UUID of a player this server knows by that name, or null
     * @throws IOException if the backup or a write fails; nothing is lost, the next start resumes
     */
    @Nonnull
    public static Result run(@Nonnull File folder, @Nonnull Function<String, InputStream> resources,
                             @Nonnull Function<String, UUID> knownPlayer) throws IOException {
        Result result = new Result();
        File backup = resumableBackup(folder);
        if (backup == null) {
            backup = backup(folder);
            writeAtomically(new File(folder, MARKER), backup.getName().getBytes(StandardCharsets.UTF_8));
        }
        result.backup = backup;

        Legacy121Keys keys = new Legacy121Keys(defaults(resources), result.problems);

        YamlConfiguration oldConfig = old(backup, "config.yml", result);
        if (oldConfig != null) keys.config(oldConfig, stock(resources, "config.yml"), changed(oldConfig, "config.yml", resources));
        if (oldConfig != null && oldConfig.getBoolean("use-permission-toplay")) result.problems.add(PLAY_PERMISSION_NOW_OPEN);
        YamlConfiguration oldMessages = old(backup, "messages.yml", result);
        if (oldMessages != null) keys.messages(changed(oldMessages, "messages.yml", resources));
        YamlConfiguration oldWords = old(backup, "words.yml", result);
        if (oldWords != null) keys.words(changed(oldWords, "words.yml", resources));

        for (String target : TARGETS) {
            if (target.equals("rewards.yml")) {
                migrateRewards(folder, backup, resources, result);
            } else if (target.equals("games.yml")) {
                migratePoints(folder, backup, knownPlayer, result);
                writeTarget(folder, target, keys.changes(target), keys.replaced(target), resources, result);
            } else {
                writeTarget(folder, target, keys.changes(target), keys.replaced(target), resources, result);
            }
        }
        Files.deleteIfExists(new File(folder, MARKER).toPath());
        return result;
    }

    /**
     * Matches 1.2.1 names to this server's players, ignoring case. When two players share a name
     * that way, only an exact-case match counts; otherwise the name is left unmatched.
     *
     * <p>A Bedrock player's name has Floodgate's prefix ({@code .} or {@code *}), and 1.2.1 saved
     * {@code .Name} as {@code Name}, so a name that matches no player is tried against the known
     * names without one leading prefix character, by the same rules.</p>
     *
     * @param names each known player's last name (null entries are skipped)
     */
    @Nonnull
    public static Function<String, UUID> knownPlayers(@Nonnull Map<UUID, String> names) {
        Map<String, List<Map.Entry<UUID, String>>> byName = new HashMap<>();
        Map<String, List<Map.Entry<UUID, String>>> byUnprefixedName = new HashMap<>();
        for (Map.Entry<UUID, String> entry : names.entrySet()) {
            String name = entry.getValue();
            if (name == null) continue;
            byName.computeIfAbsent(name.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(entry);
            if (name.length() > 1 && (name.charAt(0) == '.' || name.charAt(0) == '*')) {
                String unprefixed = name.substring(1);
                byUnprefixedName.computeIfAbsent(unprefixed.toLowerCase(Locale.ROOT), k -> new ArrayList<>())
                        .add(new AbstractMap.SimpleImmutableEntry<>(entry.getKey(), unprefixed));
            }
        }
        return name -> {
            String key = name.toLowerCase(Locale.ROOT);
            List<Map.Entry<UUID, String>> matches = byName.get(key);
            // An exact name always wins, even when it can't be told apart; only then the prefixed names
            return pick(matches != null ? matches : byUnprefixedName.get(key), name);
        };
    }

    /** The one player among those matching ignoring case: the only one, or the only exact-case one. */
    private static UUID pick(List<Map.Entry<UUID, String>> matches, String name) {
        if (matches == null) return null;
        if (matches.size() == 1) return matches.get(0).getKey();
        UUID exact = null;
        for (Map.Entry<UUID, String> match : matches) {
            if (!match.getValue().equals(name)) continue;
            if (exact != null) return null;
            exact = match.getKey();
        }
        return exact;
    }

    private static Map<String, YamlConfiguration> defaults(Function<String, InputStream> resources) throws IOException {
        Map<String, YamlConfiguration> defaults = new HashMap<>();
        for (String target : TARGETS) defaults.put(target, parse(shipped(resources, target), target));
        return defaults;
    }

    /** The old file from the backup, or null if it is missing or broken (noted as a problem). */
    private static YamlConfiguration old(File backup, String name, Result result) {
        File file = new File(backup, name);
        if (!file.exists()) return null;
        try {
            return parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8), name);
        } catch (IOException e) {
            Exception cause = e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
            ConfigLoadError error = ConfigLoadError.of(name, cause);
            String where = name + " could not be read" + (error.hasPosition()
                    ? " (line " + error.getLine() + ", column " + error.getColumn() + ")" : "");
            String original = new File(result.backup, name).getPath();
            result.problems.add(name.equals("pointsdata.yml")
                    ? where + ", so no points were moved. They are kept in " + original + "; fix that copy to recover them."
                    : where + ", so nothing in it was carried over (2.0.0's defaults are used instead). The original is in " + original);
            return null;
        }
    }

    /** The values in an old file that differ from 1.2.1's default for the same path. */
    private static Map<String, Object> changed(YamlConfiguration old, String name, Function<String, InputStream> resources)
            throws IOException {
        YamlConfiguration stock = stock(resources, name);
        Map<String, Object> changed = new LinkedHashMap<>();
        for (String path : leaves(old)) {
            Object value = old.get(path);
            if (!stock.contains(path) || !Objects.equals(plain(value), plain(stock.get(path)))) changed.put(path, value);
        }
        return changed;
    }

    private static void writeTarget(File folder, String target, YamlConfiguration changed, Set<String> replaced,
                                    Function<String, InputStream> resources, Result result) throws IOException {
        List<String> paths = leaves(changed);
        result.carried.put(target, paths.size());
        File file = new File(folder, target);
        if (paths.isEmpty()) {
            writeAtomically(file, read(resources, target));
            return;
        }
        String shipped = shipped(resources, target);
        YamlConfiguration merged = parse(shipped, target);
        // A section the old file replaces whole (trivia): the default's entries go first
        for (String section : replaced) merged.set(section, null);
        for (String path : paths) merged.set(path, changed.get(path));
        writeAtomically(file, YamlText.write(shipped, merged).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Rewards are lists the owner builds, so a changed file is kept whole, with each game's rewards
     * moved under winner spot 1 (always: 1.2.1 had no spots); games 1.2.1's file has no section for get the 2.0.0 defaults.
     */
    private static void migrateRewards(File folder, File backup, Function<String, InputStream> resources, Result result)
            throws IOException {
        File file = new File(folder, "rewards.yml");
        YamlConfiguration old = old(backup, "rewards.yml", result);
        YamlConfiguration stock = stock(resources, "rewards.yml");
        if (old == null || values(old).equals(values(stock))) {
            result.carried.put("rewards.yml", 0);
            writeAtomically(file, read(resources, "rewards.yml"));
            return;
        }
        result.carried.put("rewards.yml", changed(old, "rewards.yml", resources).size());
        String shipped = shipped(resources, "rewards.yml");
        YamlConfiguration defaults = parse(shipped, "rewards.yml");
        YamlConfiguration merged = new YamlConfiguration();
        for (String game : old.getKeys(false)) {
            Object value = old.get(game);
            if (!(value instanceof ConfigurationSection)) {
                merged.set(game, value);
                continue;
            }
            ConfigurationSection section = (ConfigurationSection) value;
            for (String key : section.getKeys(false)) {
                Object child = section.get(key);
                // 1.2.1 had no winner spots, even for rewards it named 1:, 2:...; they all become spot 1's
                if (key.equals("rewards") && child instanceof ConfigurationSection) {
                    merged.set(game + ".rewards.1", child);
                } else {
                    merged.set(game + "." + key, child);
                }
            }
        }
        for (String game : defaults.getKeys(false)) {
            if (!merged.contains(game)) merged.set(game, defaults.get(game));
        }
        writeAtomically(file, (header(shipped) + merged.saveToString()).getBytes(StandardCharsets.UTF_8));
    }

    /** The comment block at the top of a shipped file, which Bukkit's save would drop. */
    private static String header(String shipped) {
        StringBuilder header = new StringBuilder();
        for (String line : shipped.split("\n", -1)) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) break;
            header.append(line).append('\n');
        }
        return header.toString();
    }

    /**
     * pointsdata.yml ({@code Points.<name>.amount}, {@code .toggled}) → migrated-points.yml for known
     * players, pending-points.yml for the rest. Both are written before pointsdata.yml leaves the
     * folder (it stays in the backup), so the points are always on disk somewhere.
     */
    private static void migratePoints(File folder, File backup, Function<String, UUID> knownPlayer, Result result)
            throws IOException {
        YamlConfiguration old = old(backup, "pointsdata.yml", result);
        Map<UUID, int[]> moved = new LinkedHashMap<>(); // points, toggled (1/0)
        Map<UUID, String> movedNames = new HashMap<>();
        Map<String, Integer> pending = new LinkedHashMap<>();
        ConfigurationSection points = old == null ? null : old.getConfigurationSection("Points");
        if (points != null) {
            for (String name : points.getKeys(false)) {
                int amount = Math.max(0, points.getInt(name + ".amount"));
                boolean toggled = points.getBoolean(name + ".toggled", true);
                if (amount == 0 && toggled) continue; // nothing to keep
                UUID uuid = knownPlayer.apply(name);
                if (uuid != null) {
                    int[] entry = moved.computeIfAbsent(uuid, k -> new int[]{0, 1});
                    entry[0] += amount;
                    if (!toggled) entry[1] = 0;
                    movedNames.putIfAbsent(uuid, name);
                } else if (amount > 0) {
                    pending.merge(name, amount, Integer::sum);
                }
            }
        }
        result.playersMoved = moved.size();
        result.playersPending = pending.size();

        YamlConfiguration staged = new YamlConfiguration();
        for (Map.Entry<UUID, int[]> entry : moved.entrySet()) {
            String key = entry.getKey().toString();
            staged.set(key + ".name", movedNames.get(entry.getKey()));
            staged.set(key + ".points", entry.getValue()[0]);
            staged.set(key + ".toggled", entry.getValue()[1] == 1);
        }
        replace(new File(folder, MIGRATED_POINTS), moved.isEmpty() ? null : staged);
        YamlConfiguration waiting = new YamlConfiguration();
        for (Map.Entry<String, Integer> entry : pending.entrySet()) waiting.set(entry.getKey(), entry.getValue());
        replace(new File(folder, PENDING_POINTS), pending.isEmpty() ? null : waiting);
        Files.deleteIfExists(new File(folder, "pointsdata.yml").toPath());
    }

    /** Writes the file, or removes it when there is nothing to write (a rerun may have less). */
    private static void replace(File file, YamlConfiguration content) throws IOException {
        if (content == null) {
            Files.deleteIfExists(file.toPath());
        } else {
            writeAtomically(file, content.saveToString().getBytes(StandardCharsets.UTF_8));
        }
    }

    /** The backup named by the marker of a migration that was cut short, or null to make a new one. */
    private static File resumableBackup(File folder) throws IOException {
        File marker = new File(folder, MARKER);
        if (!marker.exists()) return null;
        String name = new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8).trim();
        File backup = new File(new File(folder, "backups"), name);
        if (name.isEmpty() || !backup.isDirectory()) {
            throw new IOException(MARKER + " names a backup that doesn't exist (" + backup.getPath()
                    + "); restore the 1.2.1 files from plugins/ChatGames/backups, delete " + MARKER + " and restart");
        }
        return backup;
    }

    private static File backup(File folder) throws IOException {
        File backups = new File(folder, "backups");
        String base = "1.2.1-" + new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date());
        File backup = new File(backups, base);
        for (int n = 2; backup.exists() || new File(backups, backup.getName() + ".partial").exists(); n++) {
            backup = new File(backups, base + "_" + n);
        }
        File partial = new File(backups, backup.getName() + ".partial");
        if (!partial.mkdirs()) throw new IOException("Could not create " + partial);
        for (String name : OLD_FILES) {
            File file = new File(folder, name);
            if (file.exists()) Files.copy(file.toPath(), new File(partial, name).toPath(), StandardCopyOption.COPY_ATTRIBUTES);
        }
        Files.move(partial.toPath(), backup.toPath());
        return backup;
    }

    /** 1.2.1's own default for a file. */
    private static YamlConfiguration stock(Function<String, InputStream> resources, String name) throws IOException {
        return parse(shipped(resources, LEGACY + name), name);
    }

    private static String shipped(Function<String, InputStream> resources, String name) throws IOException {
        return new String(read(resources, name), StandardCharsets.UTF_8);
    }

    /** Never leaves a half-written file: writes beside it, then swaps it in. */
    static void writeAtomically(File file, byte[] content) throws IOException {
        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        Files.write(temp.toPath(), content);
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
