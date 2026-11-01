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
}
