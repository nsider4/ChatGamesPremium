package org.nsider.chatgames.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.nsider.inventorymanager.extras.Nonnull;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Logger;

import static org.nsider.chatgames.config.YamlText.parse;

/**
 * Sets Premium up from a ChatGames Lite folder ({@code plugins/ChatGames}) on Premium's first start,
 * so an owner who upgrades keeps their settings and points without editing anything.
 *
 * <p>Premium's own default files are written with Lite's changed values laid on top
 * ({@link LiteSettings}); Premium-only games, races and settings keep Premium's defaults, so they
 * start switched on. Lite's SQLite database is copied as it is: it has Premium's main table, and
 * Premium's {@code createTables} adds the others. A Lite 1.2.1 folder is first upgraded the way Lite
 * 2.0.0 would ({@link LiteLegacyMigration}), on a copy; its points are then staged in
 * {@code migrated-points.yml} and {@code pending-points.yml}, which Premium applies once its
 * database is open and as players join.</p>
 *
 * <p>The Lite folder is only read, never changed. Everything is built in
 * {@code ChatGames-Premium.importing} and renamed to Premium's folder when complete, so a crash
 * part-way leaves no Premium folder and the next start imports again.</p>
 */
public final class LiteImport {

    /** Lite's data folder name, next to Premium's. */
    public static final String LITE_FOLDER = "ChatGames";
    static final String STAGING_SUFFIX = ".importing";
    private static final String LEGACY_COPY = "lite-1.2.1-copy";
    private static final String DEFAULT_DATABASE = "chatgames-data";
    private static final String DEFAULT_TABLE = "chatgames";
    /** Files SQLite may keep beside the database with changes not yet in it. */
    private static final String[] DATABASE_SIDE_FILES = {"-journal", "-wal", "-shm"};

    private LiteImport() {}

    /** What happened, for the log. */
    public static final class Result {
        /** Changed values carried over, per file. */
        public final Map<String, Integer> valuesCarried = new LinkedHashMap<>();
        /** Whether Lite's points database was copied (false when Lite had none). */
        public boolean dataCopied;
        /** Whether the Lite folder was 1.2.1's and was upgraded (on a copy) first. */
        public boolean ranLegacyMigration;
        /** 1.2.1 points: players matched to a UUID, and names waiting for their player to join. */
        public int playersMoved;
        public int playersPending;
        /** Changed Lite values Premium has no place for. */
        public final List<String> notCarried = new ArrayList<>();
        /** Lite files that couldn't be read, and what that means. */
        public final List<String> problems = new ArrayList<>();

        /** One line for the console. */
        @Nonnull
        public String summary(@Nonnull File liteFolder) {
            StringBuilder carried = new StringBuilder();
            for (Map.Entry<String, Integer> file : valuesCarried.entrySet()) {
                if (file.getValue() > 0) carried.append(carried.length() == 0 ? "" : ", ").append(file.getKey()).append(' ').append(file.getValue());
            }
            String points;
            if (ranLegacyMigration) {
                points = "1.2.1 points: " + playersMoved + " players moved, " + playersPending + " pending until they join";
            } else {
                points = dataCopied ? "points database copied" : "no points database found";
            }
            return "Imported ChatGames Lite from " + liteFolder.getPath() + ". Changed values carried: "
                    + (carried.length() == 0 ? "none (all defaults)" : carried) + "; " + points
                    + ". Premium-only games start switched on. The Lite folder was left as it was; remove the Lite jar.";
        }

        /** Writes the outcome to the console: problems and values not carried as warnings, then the summary. */
        public void log(@Nonnull Logger logger, @Nonnull File liteFolder) {
            for (String problem : problems) logger.warning("Lite import: " + problem);
            for (String value : notCarried) logger.warning("Lite import, not carried: " + value);
            logger.info(summary(liteFolder));
        }
    }

    /**
     * @return whether Premium has no folder yet (or an empty one) and a Lite folder is next to it
     */
    public static boolean isNeeded(@Nonnull File premiumFolder, @Nonnull File liteFolder) {
        String[] premiumFiles = premiumFolder.list();
        if (premiumFolder.exists() && (premiumFiles == null || premiumFiles.length > 0)) return false;
        if (!liteFolder.isDirectory()) return false;
        // Lite 2.0.0 always writes games.yml; 1.2.1 had config.yml with game sections, or pointsdata.yml
        return new File(liteFolder, "games.yml").isFile() && new File(liteFolder, "config.yml").isFile()
                || LiteLegacyMigration.isNeeded(liteFolder);
    }

    /** {@link #run(File, File, Function, Function)} for a server that knows no players: 1.2.1 points all wait for a join. */
    @Nonnull
    public static Result run(@Nonnull File premiumFolder, @Nonnull File liteFolder,
                             @Nonnull Function<String, InputStream> resources) throws IOException {
        return run(premiumFolder, liteFolder, resources, name -> null);
    }

    /**
     * Builds Premium's folder from the Lite folder. Call only when {@link #isNeeded} is true.
     *
     * @param resources   opens a file shipped in Premium's jar
     * @param knownPlayer for a 1.2.1 folder: the UUID of a player this server knows by that name, or null
     * @throws IOException if a file can't be copied or written; Premium's folder is then not created
     */
    @Nonnull
    public static Result run(@Nonnull File premiumFolder, @Nonnull File liteFolder,
                             @Nonnull Function<String, InputStream> resources,
                             @Nonnull Function<String, UUID> knownPlayer) throws IOException {
        Result result = new Result();
        File staging = new File(premiumFolder.getAbsoluteFile().getParentFile(), premiumFolder.getName() + STAGING_SUFFIX);
        deleteRecursively(staging.toPath()); // left by an import that was cut short
        if (!staging.mkdirs()) throw new IOException("Could not create " + staging);

        try {
            File source = liteFolder;
            if (LiteLegacyMigration.isNeeded(liteFolder)) {
                source = new File(staging, LEGACY_COPY);
                copyRecursively(liteFolder.toPath(), source.toPath());
                LiteLegacyMigration.Result legacy = LiteLegacyMigration.run(source, liteResources(resources), knownPlayer);
                result.ranLegacyMigration = true;
                result.playersMoved = legacy.playersMoved;
                result.playersPending = legacy.playersPending;
                // The copy goes away: point at the untouched originals instead
                for (String problem : legacy.problems) {
                    result.problems.add("1.2.1 upgrade: " + problem.replace(legacy.backup.getPath(), liteFolder.getPath()));
                }
            }

            YamlConfiguration liteConfig = readConfig(source);
            String database = databaseName(liteConfig);
            String premiumDatabase = insideFolder(database);
            LiteSettings settings = new LiteSettings(resources);
            settings.write(source, staging, premiumDatabase, tableName(liteConfig));
            result.valuesCarried.putAll(settings.carried);
            result.notCarried.addAll(settings.notCarried);
            result.problems.addAll(settings.problems);

            // Where Lite opened it, to where Premium will: its folder, then SQLite.Filename + ".db"
            File liteDatabase = new File(source, database + ".db");
            if (liteDatabase.isFile()) {
                File copy = new File(staging, premiumDatabase + ".db");
                File folder = copy.getParentFile();
                if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Could not create " + folder);
                Files.copy(liteDatabase.toPath(), copy.toPath(), StandardCopyOption.COPY_ATTRIBUTES);
                for (String suffix : DATABASE_SIDE_FILES) {
                    File side = new File(liteDatabase.getPath() + suffix);
                    if (side.isFile()) Files.copy(side.toPath(), new File(copy.getPath() + suffix).toPath(), StandardCopyOption.COPY_ATTRIBUTES);
                }
                result.dataCopied = true;
            }
            for (String staged : new String[]{LiteLegacyMigration.MIGRATED_POINTS, LiteLegacyMigration.PENDING_POINTS}) {
                File file = new File(source, staged);
                if (file.isFile()) Files.copy(file.toPath(), new File(staging, staged).toPath());
            }

            deleteRecursively(new File(staging, LEGACY_COPY).toPath());
            // Only an empty folder can be here (isNeeded); the rename needs it gone
            if (premiumFolder.isDirectory()) Files.delete(premiumFolder.toPath());
            try {
                Files.move(staging.toPath(), premiumFolder.toPath(), StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(staging.toPath(), premiumFolder.toPath());
            }
        } catch (IOException | RuntimeException e) {
            // Nothing half-built stays behind; the next start imports again
            try {
                deleteRecursively(staging.toPath());
            } catch (IOException cleanup) {
                e.addSuppressed(cleanup);
            }
            throw e;
        }
        return result;
    }

    /** The 1.2.1 upgrade, aimed at Lite 2.0.0's defaults so its result is exactly what Lite would have written. */
    private static Function<String, InputStream> liteResources(Function<String, InputStream> resources) {
        return name -> resources.apply(name.startsWith("legacy/") ? name : LiteSettings.STOCK + name);
    }

    private static YamlConfiguration readConfig(File folder) {
        File file = new File(folder, "config.yml");
        if (!file.isFile()) return new YamlConfiguration();
        try {
            return parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8), "config.yml");
        } catch (IOException e) {
            return new YamlConfiguration(); // reported by LiteSettings; Lite used its defaults
        }
    }

    /** Lite's database file name without .db, worked out the way Lite does (Premium always adds .db). */
    static String databaseName(YamlConfiguration liteConfig) {
        String name = liteConfig.getString("SQLite.Filename");
        if (name == null || name.trim().isEmpty()) return DEFAULT_DATABASE;
        return name.endsWith(".db") ? name.substring(0, name.length() - 3) : name;
    }

    /**
     * The database name for Premium: Lite's, unless it points outside Lite's folder ("../"), in which
     * case the copy goes straight into Premium's folder under its own name.
     */
    static String insideFolder(String database) {
        for (String part : database.split("[/\\\\]")) {
            if (part.equals("..")) return new File(database).getName();
        }
        return database;
    }

    /** Lite's table: its table_name, or "chatgames" if that wasn't a valid name (as Lite does). */
    static String tableName(YamlConfiguration liteConfig) {
        String table = liteConfig.getString("table_name");
        return table != null && table.matches("[A-Za-z0-9_]+") ? table : DEFAULT_TABLE;
    }

    private static void copyRecursively(Path from, Path to) throws IOException {
        Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.copy(file, to.resolve(from.relativize(file).toString()), StandardCopyOption.COPY_ATTRIBUTES);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) return;
        Files.walkFileTree(path, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                if (e != null) throw e;
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
