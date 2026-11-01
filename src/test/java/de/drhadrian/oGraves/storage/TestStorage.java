package de.drhadrian.oGraves.storage;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Assumptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/**
 * Test backends: YAML and SQLite in a temp folder; MariaDB and MySQL when CI provides them
 * (OGRAVES_TEST_MARIADB / OGRAVES_TEST_MYSQL = host:port, user root, password "test", database
 * ograves_test). Without them the MySQL variants are skipped with a message. Every MySQL test uses
 * its own random table prefix, so tests never see each other's data.
 */
public final class TestStorage {

    public enum Variant {
        YAML(StorageType.YAML, null),
        SQLITE(StorageType.SQLITE, null),
        MARIADB(StorageType.MYSQL, "OGRAVES_TEST_MARIADB"),
        MYSQL(StorageType.MYSQL, "OGRAVES_TEST_MYSQL");

        final StorageType type;
        final String env;

        Variant(final StorageType type, final String env) {
            this.type = type;
            this.env = env;
        }

        public StorageType type() {
            return this.type;
        }
    }

    public static final String JDBC_OPTIONS = "sslMode=DISABLED&allowPublicKeyRetrieval=true";
    private static final AtomicLong COUNTER = new AtomicLong(System.nanoTime());

    private TestStorage() {
    }

    public static Logger logger() {
        return LoggerFactory.getLogger("oGraves-test");
    }

    /** host:port of a MySQL variant; skips the test when the server isn't configured. */
    public static String hostPort(final Variant variant) {
        final String value = variant.env == null ? null : System.getenv(variant.env);
        Assumptions.assumeTrue(value != null && !value.isBlank(),
            "Skipped: no " + variant + " server. Set " + variant.env + "=host:port to run the MySQL/MariaDB variant (CI does).");
        return value;
    }

    public static String uniquePrefix() {
        return "t" + Long.toString(COUNTER.incrementAndGet(), 36) + "_";
    }

    /** Settings with {@code active} as storage.type; {@code mysqlServer} picks the server for the MySQL type. */
    public static StorageSettings settings(final StorageType active, final File folder, final Variant mysqlServer, final String prefix) {
        final YamlConfiguration config = new YamlConfiguration();
        config.set("storage.type", active.configName());
        if (mysqlServer == Variant.MARIADB || mysqlServer == Variant.MYSQL) {
            final String[] hp = hostPort(mysqlServer).split(":");
            config.set("storage.mysql.host", hp[0]);
            config.set("storage.mysql.port", Integer.parseInt(hp[1]));
            config.set("storage.mysql.database", "ograves_test");
            config.set("storage.mysql.username", "root");
            config.set("storage.mysql.password", "test");
            config.set("storage.mysql.table-prefix", prefix);
            config.set("storage.mysql.pool-size", 3);
        }
        return StorageSettings.load(config, folder, logger());
    }

    public static StorageSettings settings(final Variant variant, final File folder, final String prefix) {
        return settings(variant.type, folder, variant, prefix);
    }

    public static StorageBackend create(final Variant variant, final File folder, final String prefix, final boolean readOnly) {
        return StorageBackends.create(variant.type, settings(variant, folder, prefix), logger(), readOnly);
    }

    public static StorageBackend open(final Variant variant, final File folder, final String prefix) {
        final StorageBackend backend = create(variant, folder, prefix, false);
        backend.open().join();
        return backend;
    }

    public static Connection mysql(final Variant variant) throws SQLException {
        final String hp = hostPort(variant);
        return DriverManager.getConnection("jdbc:mysql://" + hp + "/ograves_test?" + JDBC_OPTIONS, "root", "test");
    }

    // ------------------------------------------------------------------ sample data

    /** A grave with every field set, odd characters in the names and arbitrary item bytes. */
    public static GraveRecord grave() {
        return new GraveRecord(UUID.randomUUID(), UUID.randomUUID(), "Stéve_1", UUID.randomUUID(), "wörld nether", 10, -63, -5,
            "wall", "minecraft:stone_brick_wall[east=none,north=none,south=none,up=true,waterlogged=false,west=none]",
            "minecraft:water[level=0]", "minecraft:air", new byte[]{1, 2, 3, 0, -1}, 37, 1_700_000_000_000L, 1_700_010_800_000L,
            "active", true, false, UUID.randomUUID() + "=Alex;" + UUID.randomUUID() + "=Bob",
            new byte[]{1, 2, 3, 0, -1, 4}, 40, 0L, "", null);
    }

    /** An expired grave without trusted players, no xp and empty item data. */
    public static GraveRecord expiredGrave() {
        return new GraveRecord(UUID.randomUUID(), UUID.randomUUID(), "Alex", UUID.randomUUID(), "world", 0, 64, 0,
            "slab", "minecraft:stone_brick_slab[type=top,waterlogged=false]", "minecraft:stone", "minecraft:grass_block[snowy=false]",
            new byte[]{1, 0, 0, 0, 0}, 0, 1L, 2L, "expired", false, true, "",
            new byte[]{1, 0, 0, 0, 0}, 0, 0L, "", null);
    }

    /** A grave looted by a player: finished, with who did it and when, and a snapshot that differs from its (empty) contents. */
    public static GraveRecord lootedGrave(final UUID owner, final long createdAt) {
        return new GraveRecord(UUID.randomUUID(), owner, "Owner", UUID.randomUUID(), "world", 3, 70, -9,
            "headstone", "minecraft:barrier[waterlogged=false]", "minecraft:air", "minecraft:air",
            new byte[]{1, 0, 0, 0, 0}, 0, createdAt, createdAt + 10_800_000L, "looted", false, false, "",
            new byte[]{1, 9, 9}, 12, createdAt + 60_000L, "Lööter", UUID.randomUUID());
    }

    public static LootRecord loot(final UUID owner, final UUID looter, final long time) {
        return new LootRecord(0, UUID.randomUUID(), time, looter, "Lööter", owner, "Owner", "trusted", new byte[]{1, 7}, 16, 5,
            UUID.randomUUID(), 1, 2, 3);
    }

    public static <R> void assertSameRecord(final RecordType<R> type, final R expected, final R actual) {
        assertArrayEquals(type.checksum(expected), type.checksum(actual), () -> type + " " + type.key(expected) + " changed");
    }
}
