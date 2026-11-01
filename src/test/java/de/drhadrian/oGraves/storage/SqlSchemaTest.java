package de.drhadrian.oGraves.storage;

import de.drhadrian.oGraves.storage.TestStorage.Variant;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The SQL schema: version stamp, prefixes, and refusing data from a newer version. */
class SqlSchemaTest {

    @TempDir
    File folder;

    private final String prefix = TestStorage.uniquePrefix();

    private Connection connect(final Variant variant) throws SQLException {
        if (variant == Variant.SQLITE) {
            return DriverManager.getConnection("jdbc:sqlite:" + new File(this.folder, "graves.db").getAbsolutePath());
        }
        return TestStorage.mysql(variant);
    }

    /** SQLite always uses ograves_; MySQL the configured prefix. */
    private String tablePrefix(final Variant variant) {
        return variant == Variant.SQLITE ? StorageSettings.SQLITE_PREFIX : this.prefix;
    }

    @ParameterizedTest
    @EnumSource(value = Variant.class, names = {"SQLITE", "MARIADB", "MYSQL"})
    void newStorageGetsTheVersionStampAndPrefixedTables(final Variant variant) throws Exception {
        try (StorageBackend backend = TestStorage.open(variant, this.folder, this.prefix)) {
            backend.graves().save(TestStorage.grave()).join();
        }
        try (Connection c = this.connect(variant);
             PreparedStatement ps = c.prepareStatement("SELECT value FROM " + this.tablePrefix(variant) + "meta WHERE name = ?")) {
            ps.setString(1, "schema_version");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("2", rs.getString(1));
            }
            try (ResultSet rs = c.createStatement().executeQuery("SELECT COUNT(*) FROM " + this.tablePrefix(variant) + "graves")) {
                rs.next();
                assertEquals(1, rs.getInt(1));
            }
        }
    }

    @ParameterizedTest
    @EnumSource(value = Variant.class, names = {"SQLITE", "MARIADB", "MYSQL"})
    void aNewerSchemaIsRefusedAndLeftAlone(final Variant variant) throws Exception {
        try (StorageBackend backend = TestStorage.open(variant, this.folder, this.prefix)) {
            backend.graves().save(TestStorage.grave()).join();
        }
        try (Connection c = this.connect(variant);
             PreparedStatement ps = c.prepareStatement("UPDATE " + this.tablePrefix(variant) + "meta SET value = ? WHERE name = ?")) {
            ps.setString(1, "7");
            ps.setString(2, "schema_version");
            assertEquals(1, ps.executeUpdate());
        }
        final StorageBackend backend = TestStorage.create(variant, this.folder, this.prefix, false);
        try {
            final CompletionException error = assertThrows(CompletionException.class, () -> backend.open().join());
            assertTrue(StorageException.reason(error).contains("schema version 7"), StorageException.reason(error));
        } finally {
            backend.close();
        }
        try (Connection c = this.connect(variant);
             ResultSet rs = c.createStatement().executeQuery("SELECT COUNT(*) FROM " + this.tablePrefix(variant) + "graves")) {
            rs.next();
            assertEquals(1, rs.getInt(1), "nothing was changed");
        }
    }

    @ParameterizedTest
    @EnumSource(value = Variant.class, names = {"MARIADB", "MYSQL"})
    void twoPrefixesShareOneDatabaseWithoutSeeingEachOther(final Variant variant) {
        final String other = TestStorage.uniquePrefix();
        try (StorageBackend first = TestStorage.open(variant, this.folder, this.prefix);
             StorageBackend second = TestStorage.open(variant, this.folder, other)) {
            first.graves().save(TestStorage.grave()).join();
            assertEquals(1, first.graves().count().join());
            assertEquals(0, second.graves().count().join());
        }
    }

    /** A database from oGraves 1.0/1.1 (schema 1): upgraded after a backup, every grave kept, its contents become its snapshot. */
    @ParameterizedTest
    @EnumSource(value = Variant.class, names = {"SQLITE", "MARIADB", "MYSQL"})
    void schema1IsUpgradedAfterABackup(final Variant variant) throws Exception {
        final String p = this.tablePrefix(variant);
        final boolean sqlite = variant == Variant.SQLITE;
        final String uuid = sqlite ? "TEXT" : "VARCHAR(36)";
        final String name = sqlite ? "TEXT" : "VARCHAR(64)";
        final String blob = sqlite ? "BLOB" : "MEDIUMBLOB";
        final UUID id = UUID.randomUUID();
        try (Connection c = this.connect(variant); Statement st = c.createStatement()) {
            st.execute("CREATE TABLE " + p + "graves (id " + uuid + " PRIMARY KEY, owner " + uuid + " NOT NULL, owner_name " + name + " NOT NULL, "
                + "world " + uuid + " NOT NULL, world_name TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL, "
                + "style " + name + " NOT NULL, placed_base TEXT NOT NULL, original_base TEXT NOT NULL, original_head TEXT NOT NULL, "
                + "contents " + blob + " NOT NULL, xp INTEGER NOT NULL, created_at BIGINT NOT NULL, expires_at BIGINT NOT NULL, "
                + "state " + name + " NOT NULL, placed INTEGER NOT NULL, warned INTEGER NOT NULL, trusted TEXT NOT NULL)");
            st.execute("CREATE TABLE " + p + "meta (name VARCHAR(64) PRIMARY KEY, value VARCHAR(255) NOT NULL)");
            st.execute("INSERT INTO " + p + "meta (name, value) VALUES ('schema_version', '1')");
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + p + "graves VALUES (?, ?, 'Steve', ?, 'world', 1, 64, 2, 'wall', "
                + "'minecraft:stone_brick_wall', 'minecraft:air', 'minecraft:air', ?, 9, 100, 200, 'active', 1, 0, '')")) {
                ps.setString(1, id.toString());
                ps.setString(2, UUID.randomUUID().toString());
                ps.setString(3, UUID.randomUUID().toString());
                ps.setBytes(4, new byte[]{1, 0, 0, 0, 0});
                ps.executeUpdate();
            }
        }
        try (StorageBackend backend = TestStorage.open(variant, this.folder, this.prefix)) {
            assertEquals(2, backend.formatVersion());
            final GraveRecord grave = backend.graves().find(id).join();
            assertEquals("Steve", grave.ownerName());
            assertEquals(java.util.Arrays.toString(new byte[]{1, 0, 0, 0, 0}), java.util.Arrays.toString(grave.snapshot()), "snapshot = contents");
            assertEquals(9, grave.snapshotXp());
            assertEquals(0L, grave.finishedAt());
            assertEquals("", grave.finishedBy());
            assertEquals(null, grave.finishedById());
            // the new columns work
            backend.graves().save(TestStorage.lootedGrave(grave.owner(), 300L)).join();
            assertEquals(2, backend.graves().countOfOwner(grave.owner()).join());
            assertEquals(1, backend.graves().findLive().join().size());
        }
        try (Connection c = this.connect(variant);
             PreparedStatement ps = c.prepareStatement("SELECT value FROM " + p + "meta WHERE name = 'schema_version'");
             ResultSet rs = ps.executeQuery()) {
            assertTrue(rs.next());
            assertEquals("2", rs.getString(1));
        }
        if (sqlite) {
            final File[] backups = new File(this.folder, "backups").listFiles((dir, file) -> file.startsWith("graves-schema-v1-"));
            assertTrue(backups != null && backups.length == 1, "backed up first");
        } else {
            try (Connection c = this.connect(variant);
                 ResultSet rs = c.getMetaData().getTables(c.getCatalog(), null, p + "graves_bak_%", new String[]{"TABLE"})) {
                assertTrue(rs.next(), "backup table made first");
            }
        }
    }
}
