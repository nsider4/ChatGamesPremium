package org.nsider.chatgames.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.nsider.chatgames.model.player.PlayerRepository;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Premium's first start next to a ChatGames Lite folder: a Lite 2.0.0 folder built from Lite's own
 * default files (legacy/lite-2.0.0) with an owner's changes, and the 1.2.1 fixture.
 */
class LiteImportTest {

    private static final Function<String, InputStream> RESOURCES = name -> LiteImportTest.class.getClassLoader().getResourceAsStream(name);
    private static final String[] LITE_GAMES = {"unscramble", "unreverse", "reaction", "fillout", "random", "math", "variable",
            "trivia", "clickable", "hoverable"};
    private static final String[] OLD_FILES = {"config.yml", "messages.yml", "words.yml", "rewards.yml", "pointsdata.yml"};
    private static final UUID PLAYER = UUID.fromString("0f7c3c43-3b55-4d8b-9b0e-2d3a3c7f0a11");
    private static final UUID STEVE = UUID.fromString("8667ba71-b85a-4004-af54-457a9734eed7");

    @TempDir
    File plugins;

    private File lite;
    private File premium;

    @BeforeEach
    void installLite() throws Exception {
        lite = new File(plugins, "ChatGames");
        premium = new File(plugins, "ChatGames-Premium");
        assertTrue(lite.mkdirs());
        for (String name : LiteSettings.FILES) copy(LiteSettings.STOCK + name, new File(lite, name));
        edit("config.yml", "time_minutes", 10);
        edit("games.yml", "unscramble.timeToGuess_seconds", 30);
        edit("words.yml", "unscramble.Words", Arrays.asList("Cobblestone", "Spawner"));
        edit("rewards.yml", "unscramble.rewards.1.reward_2.data", Arrays.asList("[consolecmd] give %player% emerald 4"));
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + new File(lite, "chatgames-data.db"));
             Statement statement = connection.createStatement()) {
            // Lite's table, exactly as Lite 2.0.0 creates it
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS chatgames (UUID VARCHAR(36) NOT NULL, POINTS INT NOT NULL,"
                    + " toggled BOOLEAN NOT NULL, sound BOOLEAN NOT NULL, PRIMARY KEY (UUID))");
            try (PreparedStatement insert = connection.prepareStatement("INSERT INTO chatgames VALUES (?, ?, ?, ?)")) {
                insert.setString(1, PLAYER.toString());
                insert.setInt(2, 5);
                insert.setBoolean(3, false);
                insert.setBoolean(4, true);
                insert.executeUpdate();
            }
        }
    }

    @Test
    void skipsWhenPremiumFolderExists() throws IOException {
        assertTrue(LiteImport.isNeeded(premium, lite));
        assertTrue(premium.mkdirs());
        assertTrue(LiteImport.isNeeded(premium, lite), "an empty folder holds nothing to overwrite");
        Files.write(new File(premium, "config.yml").toPath(), "time_minutes: 3\n".getBytes(StandardCharsets.UTF_8));
        assertFalse(LiteImport.isNeeded(premium, lite));
        assertFalse(LiteImport.isNeeded(new File(plugins, "Other"), new File(plugins, "Missing")), "no Lite folder");
        File unrelated = new File(plugins, "Unrelated");
        assertTrue(unrelated.mkdirs());
        Files.write(new File(unrelated, "config.yml").toPath(), "something: else\n".getBytes(StandardCharsets.UTF_8));
        assertFalse(LiteImport.isNeeded(new File(plugins, "Other"), unrelated), "not a Lite folder");
    }

    @Test
    void mergesOntoPremiumDefaults() throws IOException {
        LiteImport.Result result = LiteImport.run(premium, lite, RESOURCES);

        YamlConfiguration games = yaml("games.yml");
        assertTrue(games.getBoolean("sequence.enable"), "Premium-only games start on");
        assertEquals(30, games.getInt("unscramble.timeToGuess_seconds"));
        assertEquals(1, games.getInt("unscramble.winners"), "Premium-only keys keep Premium's default");
        YamlConfiguration config = yaml("config.yml");
        assertEquals("chatgames_fastest_times", config.getString("fastest_times_table"));
        assertEquals(10, config.getInt("time_minutes"));
        assertEquals("SQLite", config.getString("Storage"));
        assertEquals(premiumDefault("messages.yml").getStringList("help_command"), yaml("messages.yml").getStringList("help_command"),
                "Lite's own help message isn't an owner change");

        assertEquals(1, (int) result.valuesCarried.get("config.yml"));
        assertEquals(1, (int) result.valuesCarried.get("games.yml"));
        assertEquals(0, (int) result.valuesCarried.get("messages.yml"));
        assertArrayEquals(read("messages.yml"), Files.readAllBytes(new File(premium, "messages.yml").toPath()), "unchanged files as shipped");
        assertTrue(result.notCarried.isEmpty(), result.notCarried.toString());
        assertFalse(new File(plugins, "ChatGames-Premium" + LiteImport.STAGING_SUFFIX).exists(), "the staging folder became Premium's");
    }

    @Test
    void listsAndRewardsReplaceWholeSections() throws IOException {
        LiteImport.Result result = LiteImport.run(premium, lite, RESOURCES);

        YamlConfiguration liteWords = YamlConfiguration.loadConfiguration(new File(lite, "words.yml"));
        assertEquals(liteWords.getStringList("unscramble.Words"), yaml("words.yml").getStringList("unscramble.Words"));
        YamlConfiguration liteRewards = YamlConfiguration.loadConfiguration(new File(lite, "rewards.yml"));
        YamlConfiguration rewards = yaml("rewards.yml");
        assertEquals(YamlText.values(liteRewards.getConfigurationSection("unscramble")), YamlText.values(rewards.getConfigurationSection("unscramble")));
        assertEquals(YamlText.values(premiumDefault("rewards.yml").getConfigurationSection("memorize")),
                YamlText.values(rewards.getConfigurationSection("memorize")));
        assertEquals(YamlText.values(premiumDefault("words.yml").getConfigurationSection("trivia")),
                YamlText.values(yaml("words.yml").getConfigurationSection("trivia")), "unchanged sections stay Premium's");
        assertEquals(1, (int) result.valuesCarried.get("rewards.yml"));
    }

    @Test
    void copiesTheDatabase() throws Exception {
        LiteImport.Result result = LiteImport.run(premium, lite, RESOURCES);

        assertTrue(result.dataCopied);
        String url = "jdbc:sqlite:" + new File(premium, "chatgames-data.db");
        PlayerRepository repository = new PlayerRepository(() -> DriverManager.getConnection(url),
                "chatgames", "chatgames_fastest_times", "chatgames_stats");
        repository.createTables();
        assertEquals(5, repository.load(PLAYER).getPoints());
        assertFalse(repository.load(PLAYER).isToggled());
    }

    @Test
    void importsAnOld121FolderToo() throws IOException {
        File old = new File(plugins, "old121");
        assertTrue(old.mkdirs());
        for (String name : OLD_FILES) copy("migration/1.2.1-changed/" + name, new File(old, name));
        assertTrue(LiteImport.isNeeded(premium, old));

        LiteImport.Result result = LiteImport.run(premium, old, RESOURCES, name -> name.equals("Steve") ? STEVE : null);

        assertTrue(result.ranLegacyMigration);
        assertFalse(result.dataCopied, "1.2.1 kept points in pointsdata.yml");
        // The values LiteLegacyMigrationTest.carriesChangedValues checks in Lite
        YamlConfiguration config = yaml("config.yml");
        assertEquals(10, config.getInt("time_minutes"));
        assertFalse(config.contains("timeToGuess_seconds"));
        assertEquals("", config.getString("GameSounds.game-start"));
        assertEquals("minecraft:entity.experience_orb.pickup", config.getString("GameSounds.win"));
        YamlConfiguration games = yaml("games.yml");
        for (String game : LITE_GAMES) assertEquals(30, games.getInt(game + ".timeToGuess_seconds"), game);
        assertEquals(premiumDefault("games.yml").getInt("sequence.timeToGuess_seconds"), games.getInt("sequence.timeToGuess_seconds"),
                "Premium-only games keep their own time");
        assertTrue(games.getBoolean("sequence.enable"));
        assertEquals("8-8", games.getString("random.lengthRange"));
        assertEquals(Arrays.asList("+", "x"), games.getStringList("math.operators"));
        assertEquals(Arrays.asList("Cobblestone", "Spawner"), yaml("words.yml").getStringList("unscramble.Words"));

        // The points, staged for Premium to apply once its database is open and as players join
        YamlConfiguration staged = yaml(LiteLegacyMigration.MIGRATED_POINTS);
        assertEquals(5, staged.getInt(STEVE + ".points"));
        assertFalse(staged.getBoolean(STEVE + ".toggled"));
        assertEquals(3, yaml(LiteLegacyMigration.PENDING_POINTS).getInt("Ghost"));
        assertEquals(1, result.playersMoved);
        assertEquals(1, result.playersPending);
        assertFalse(new File(premium, "pointsdata.yml").exists());
        assertFalse(new File(premium, "backups").exists(), "the Lite folder is the backup; the copy is gone");
        assertFalse(new File(premium, "lite-1.2.1-copy").exists());
    }

    @Test
    void neverTouchesTheLiteFolder() throws Exception {
        Map<String, String> before = snapshot(lite.toPath());
        LiteImport.run(premium, lite, RESOURCES);
        assertEquals(before, snapshot(lite.toPath()));

        File old = new File(plugins, "old121");
        assertTrue(old.mkdirs());
        for (String name : OLD_FILES) copy("migration/1.2.1-changed/" + name, new File(old, name));
        Map<String, String> oldBefore = snapshot(old.toPath());
        LiteImport.run(new File(plugins, "Premium2"), old, RESOURCES);
        assertEquals(oldBefore, snapshot(old.toPath()));
    }

    @Test
    void valuesPremiumHasNoPlaceForAreListed() throws IOException {
        edit("messages.yml", "my_custom_message", "&aHi");
        edit("config.yml", "Storage", "MySQL");
        edit("rewards.yml", "my_game.rewards.1.r.data", Arrays.asList("[broadcast] hi"));

        LiteImport.Result result = LiteImport.run(premium, lite, RESOURCES);

        assertEquals(3, result.notCarried.size(), result.notCarried.toString());
        assertTrue(result.notCarried.get(0).startsWith("config.yml Storage"));
        assertEquals("SQLite", yaml("config.yml").getString("Storage"), "Lite's points are in SQLite");
        assertFalse(yaml("messages.yml").contains("my_custom_message"));
        assertFalse(yaml("rewards.yml").contains("my_game"));
    }

    @Test
    void aGameOffInLiteStaysOff() throws IOException {
        edit("games.yml", "trivia", null);
        edit("games.yml", "math.enable", false);
        edit("games.yml", "reaction.enable", null);

        LiteImport.run(premium, lite, RESOURCES);

        YamlConfiguration games = yaml("games.yml");
        assertFalse(games.getBoolean("trivia.enable"), "a missing section was off in Lite");
        assertFalse(games.getBoolean("math.enable"));
        assertFalse(games.getBoolean("reaction.enable"), "a missing enable was off in Lite");
        assertTrue(games.isConfigurationSection("trivia"), "the rest of Premium's section is kept");
        assertTrue(games.getBoolean("unscramble.enable"));
    }

    @Test
    void automaticGamesOffInLiteStayOff() throws IOException {
        // Lite turns the rotation off with any time_minutes of 0 or less; Premium only with -1 (0 is back-to-back games)
        edit("config.yml", "time_minutes", 0);
        LiteImport.run(premium, lite, RESOURCES);
        assertEquals(-1, yaml("config.yml").getInt("time_minutes"));

        edit("config.yml", "time_minutes", -5);
        LiteImport.run(new File(plugins, "Premium2"), lite, RESOURCES);
        assertEquals(-1, parsed(new String(Files.readAllBytes(new File(plugins, "Premium2/config.yml").toPath()),
                StandardCharsets.UTF_8)).getInt("time_minutes"));
    }

    @Test
    void aCustomDatabaseNameIsKept() throws IOException {
        edit("config.yml", "SQLite.Filename", "points.db");
        edit("config.yml", "table_name", "cg_points");
        Files.move(new File(lite, "chatgames-data.db").toPath(), new File(lite, "points.db").toPath());

        LiteImport.Result result = LiteImport.run(premium, lite, RESOURCES);

        assertTrue(result.dataCopied);
        assertTrue(new File(premium, "points.db").isFile());
        assertEquals("points", yaml("config.yml").getString("SQLite.Filename"), "Premium adds .db itself");
        assertEquals("cg_points", yaml("config.yml").getString("table_name"));
    }

    @Test
    void aDatabaseInASubfolderStaysAtTheSamePlace() throws Exception {
        edit("config.yml", "SQLite.Filename", "data/points");
        assertTrue(new File(lite, "data").mkdirs());
        Files.move(new File(lite, "chatgames-data.db").toPath(), new File(lite, "data/points.db").toPath());

        LiteImport.Result result = LiteImport.run(premium, lite, RESOURCES);

        assertTrue(result.dataCopied);
        assertEquals("data/points", yaml("config.yml").getString("SQLite.Filename"));
        // Where Premium opens it: the data folder, then Filename + ".db"
        String url = "jdbc:sqlite:" + new File(premium, yaml("config.yml").getString("SQLite.Filename") + ".db");
        PlayerRepository repository = new PlayerRepository(() -> DriverManager.getConnection(url),
                "chatgames", "chatgames_fastest_times", "chatgames_stats");
        repository.createTables();
        assertEquals(5, repository.load(PLAYER).getPoints());
    }

    @Test
    void aDatabaseOutsideTheLiteFolderIsCopiedIn() throws Exception {
        edit("config.yml", "SQLite.Filename", "../shared/points");
        File shared = new File(plugins, "shared");
        assertTrue(shared.mkdirs());
        Files.move(new File(lite, "chatgames-data.db").toPath(), new File(shared, "points.db").toPath());

        LiteImport.Result result = LiteImport.run(premium, lite, RESOURCES);

        assertTrue(result.dataCopied);
        assertEquals("points", yaml("config.yml").getString("SQLite.Filename"), "kept inside Premium's folder");
        assertTrue(new File(premium, "points.db").isFile());
    }

    @Test
    void aFailedImportLeavesNothingBehind() {
        Function<String, InputStream> missingRewards = name -> name.equals("rewards.yml") ? null : RESOURCES.apply(name);

        assertThrows(IOException.class, () -> LiteImport.run(premium, lite, missingRewards));

        assertFalse(new File(plugins, "ChatGames-Premium" + LiteImport.STAGING_SUFFIX).exists());
        assertFalse(premium.exists());
        assertTrue(LiteImport.isNeeded(premium, lite), "the next start tries again");
    }

    @Test
    void aBrokenLiteFileFallsBackToPremiumsDefaults() throws IOException {
        Files.write(new File(lite, "messages.yml").toPath(), "\tbroken: [".getBytes(StandardCharsets.UTF_8));

        LiteImport.Result result = LiteImport.run(premium, lite, RESOURCES);

        assertEquals(1, result.problems.size());
        assertTrue(result.problems.get(0).startsWith("messages.yml could not be read"), result.problems.get(0));
        assertArrayEquals(read("messages.yml"), Files.readAllBytes(new File(premium, "messages.yml").toPath()));
        assertEquals(10, yaml("config.yml").getInt("time_minutes"), "the other files are still imported");
    }

    @Test
    void anImportCutShortIsStartedOver() throws IOException {
        File staging = new File(plugins, "ChatGames-Premium" + LiteImport.STAGING_SUFFIX);
        assertTrue(new File(staging, "half").mkdirs());
        Files.write(new File(staging, "config.yml").toPath(), "half: written\n".getBytes(StandardCharsets.UTF_8));
        assertTrue(LiteImport.isNeeded(premium, lite), "no Premium folder yet");

        LiteImport.run(premium, lite, RESOURCES);

        assertEquals(10, yaml("config.yml").getInt("time_minutes"));
        assertFalse(new File(premium, "half").exists());
        assertFalse(staging.exists());
        assertNotEquals(0, premium.list().length);
    }

    @Test
    void bedrockPlayersMatchWithoutTheirFloodgatePrefix() {
        UUID bedrock = UUID.randomUUID();
        UUID star = UUID.randomUUID();
        UUID javaNotch = UUID.randomUUID();
        UUID bedrockNotch = UUID.randomUUID();
        Map<UUID, String> offline = new HashMap<>();
        offline.put(bedrock, ".BedrockSteve");
        offline.put(star, "*Alex");
        offline.put(javaNotch, "Notch");
        offline.put(bedrockNotch, ".Notch");
        offline.put(UUID.randomUUID(), ".Twin");
        offline.put(UUID.randomUUID(), "*Twin");
        offline.put(UUID.randomUUID(), "..Double");
        Function<String, UUID> known = LiteLegacyMigration.knownPlayers(offline);

        // 1.2.1 saved ".BedrockSteve" as "BedrockSteve": Bukkit drops the empty path segment
        assertEquals(bedrock, known.apply("BedrockSteve"));
        assertEquals(bedrock, known.apply("bedrocksteve"));
        assertEquals(star, known.apply("Alex"));
        assertEquals(star, known.apply("*Alex"));
        assertEquals(javaNotch, known.apply("Notch"), "the exact name wins over a prefixed one");
        assertNull(known.apply("Twin"), "two prefixed players: parked");
        assertNull(known.apply("Double"), "one prefix character at most");
    }

    @Test
    void warnsThatThePlayPermissionNowGoesToEveryoneFor121Only() throws IOException {
        File old = new File(plugins, "old121");
        assertTrue(old.mkdirs());
        for (String name : OLD_FILES) copy("migration/1.2.1-changed/" + name, new File(old, name));
        File config = new File(old, "config.yml");
        String text = new String(Files.readAllBytes(config.toPath()), StandardCharsets.UTF_8);
        Files.write(config.toPath(), text.replace("use-permission-toplay: false", "use-permission-toplay: true").getBytes(StandardCharsets.UTF_8));
        List<LogRecord> records = new ArrayList<>();

        LiteImport.run(premium, old, RESOURCES).log(captured(records), old);

        assertTrue(yaml("config.yml").getBoolean("use-permission-toplay"), "still carried");
        LogRecord warning = records.stream().filter(r -> r.getMessage().contains("chatgames.play")).findFirst().orElse(null);
        assertNotNull(warning, records.toString());
        assertEquals(Level.WARNING, warning.getLevel());
        assertTrue(warning.getMessage().contains("lp group default permission set chatgames.play false"), warning.getMessage());
    }

    @Test
    void noPermissionWarningWhenNothingChangesForThePlayers() throws IOException {
        // Lite 2.0.0 already gave chatgames.play to everyone, as Premium does
        edit("config.yml", "use-permission-toplay", true);
        List<LogRecord> records = new ArrayList<>();
        LiteImport.run(premium, lite, RESOURCES).log(captured(records), lite);
        assertTrue(yaml("config.yml").getBoolean("use-permission-toplay"));

        // A 1.2.1 folder that didn't ask for the permission
        File old = new File(plugins, "old121");
        assertTrue(old.mkdirs());
        for (String name : OLD_FILES) copy("migration/1.2.1-changed/" + name, new File(old, name));
        LiteImport.run(new File(plugins, "Premium2"), old, RESOURCES).log(captured(records), old);

        assertTrue(records.stream().noneMatch(r -> r.getMessage().contains("chatgames.play")), records.toString());
        assertEquals(2, records.stream().filter(r -> r.getLevel() == Level.INFO && r.getMessage().startsWith("Imported ChatGames Lite")).count());
    }

    private static Logger captured(List<LogRecord> records) {
        Logger logger = Logger.getLogger("LiteImportTest.log");
        logger.setUseParentHandlers(false); // keeps the build output clean
        for (Handler handler : logger.getHandlers()) logger.removeHandler(handler);
        logger.addHandler(new Handler() {
            @Override public void publish(LogRecord record) { records.add(record); }
            @Override public void flush() {}
            @Override public void close() {}
        });
        return logger;
    }

    private void copy(String resource, File to) throws IOException {
        try (InputStream in = RESOURCES.apply(resource)) {
            Files.copy(in, to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void edit(String file, String path, Object value) throws IOException {
        File target = new File(lite, file);
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(target);
        yaml.set(path, value);
        yaml.save(target);
    }

    private YamlConfiguration yaml(String name) throws IOException {
        return parsed(new String(Files.readAllBytes(new File(premium, name).toPath()), StandardCharsets.UTF_8));
    }

    private static YamlConfiguration premiumDefault(String name) throws IOException {
        return parsed(new String(read(name), StandardCharsets.UTF_8));
    }

    private static YamlConfiguration parsed(String text) throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(text);
        } catch (InvalidConfigurationException e) {
            throw new IOException(e);
        }
        return yaml;
    }

    private static byte[] read(String resource) throws IOException {
        try (InputStream in = RESOURCES.apply(resource)) {
            return YamlText.readAll(in);
        }
    }

    /** Every file under a folder, with its size, time and content hash. */
    private static Map<String, String> snapshot(Path folder) throws IOException {
        Map<String, String> files = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(folder)) {
            for (Path path : (Iterable<Path>) walk::iterator) {
                String key = folder.relativize(path).toString();
                if (Files.isDirectory(path)) {
                    files.put(key + "/", String.valueOf(Files.getLastModifiedTime(path).toMillis()));
                } else {
                    files.put(key, Files.size(path) + " " + Files.getLastModifiedTime(path).toMillis() + " "
                            + Arrays.hashCode(Files.readAllBytes(path)));
                }
            }
        }
        return files;
    }
}
