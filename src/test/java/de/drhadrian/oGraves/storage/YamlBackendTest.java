package de.drhadrian.oGraves.storage;

import de.drhadrian.oGraves.storage.TestStorage.Variant;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What only the YAML backend has: files an admin can open, edit and break. */
class YamlBackendTest {

    @TempDir
    File folder;

    private File data(final String name) {
        return new File(this.folder, "data/" + name);
    }

    private StorageBackend open() {
        return TestStorage.open(Variant.YAML, this.folder, "");
    }

    @Test
    void createsReadableFilesWithTheFormatVersion() {
        try (StorageBackend backend = this.open()) {
            backend.graves().save(TestStorage.grave()).join();
        }
        final YamlConfiguration meta = YamlConfiguration.loadConfiguration(this.data("meta.yml"));
        assertEquals(2, meta.getInt("format-version"));
        final YamlConfiguration graves = YamlConfiguration.loadConfiguration(this.data("graves.yml"));
        assertEquals(1, graves.getKeys(false).size());
        final String id = graves.getKeys(false).iterator().next();
        assertEquals("Stéve_1", graves.getString(id + ".owner-name"));
        assertEquals("wall", graves.getString(id + ".style"));
        assertEquals(37, graves.getInt(id + ".xp"));
        assertEquals("minecraft:water[level=0]", graves.getString(id + ".original-base"));
    }

    @Test
    void lootLogIsSplitByMonth() {
        final UUID owner = UUID.randomUUID();
        try (StorageBackend backend = this.open()) {
            backend.loots().add(TestStorage.loot(owner, UUID.randomUUID(), Instant.parse("2026-09-30T23:59:00Z").toEpochMilli()));
            backend.loots().add(TestStorage.loot(owner, UUID.randomUUID(), Instant.parse("2026-10-01T00:01:00Z").toEpochMilli()));
            backend.flush().join();
        }
        assertTrue(this.data("loot/2026-09.yml").isFile());
        assertTrue(this.data("loot/2026-10.yml").isFile());
        try (StorageBackend backend = this.open()) {
            assertEquals(2, backend.loots().ofPlayer(owner, 1, 10).join().size());
        }
    }

    @Test
    void brokenFileStopsOpeningAndIsNeverOverwritten() throws Exception {
        try (StorageBackend backend = this.open()) {
            backend.graves().save(TestStorage.grave()).join();
        }
        final String broken = "abc: [unclosed\n";
        Files.writeString(this.data("graves.yml").toPath(), broken, StandardCharsets.UTF_8);
        final StorageBackend backend = TestStorage.create(Variant.YAML, this.folder, "", false);
        try {
            final CompletionException error = assertThrows(CompletionException.class, () -> backend.open().join());
            assertTrue(StorageException.reason(error).contains("data/graves.yml can't be read"), StorageException.reason(error));
        } finally {
            backend.close();
        }
        assertEquals(broken, Files.readString(this.data("graves.yml").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    void unreadableEntriesAreKeptAndCounted() throws Exception {
        final GraveRecord good = TestStorage.grave();
        try (StorageBackend backend = this.open()) {
            backend.graves().save(good).join();
        }
        final YamlConfiguration graves = YamlConfiguration.loadConfiguration(this.data("graves.yml"));
        graves.set("not-a-uuid.owner", "nobody");
        graves.save(this.data("graves.yml"));

        try (StorageBackend backend = this.open()) {
            assertEquals(1, backend.graves().findAll().join().size(), "the broken entry is skipped");
            assertEquals(2, backend.graves().count().join(), "but counted, so a migration notices it");
            backend.graves().save(TestStorage.grave()).join(); // rewrites graves.yml
        }
        assertTrue(YamlConfiguration.loadConfiguration(this.data("graves.yml")).contains("not-a-uuid"), "kept for the admin to fix");
    }

    @Test
    void newerFormatIsRefused() throws Exception {
        try (StorageBackend backend = this.open()) {
            backend.graves().save(TestStorage.grave()).join();
        }
        final YamlConfiguration meta = YamlConfiguration.loadConfiguration(this.data("meta.yml"));
        meta.set("format-version", 7);
        meta.save(this.data("meta.yml"));
        final StorageBackend backend = TestStorage.create(Variant.YAML, this.folder, "", false);
        try {
            final CompletionException error = assertThrows(CompletionException.class, () -> backend.open().join());
            assertTrue(StorageException.reason(error).contains("format version 7"), StorageException.reason(error));
        } finally {
            backend.close();
        }
    }

    @Test
    void writesLeaveNoTempFiles() throws Exception {
        try (StorageBackend backend = this.open()) {
            for (int i = 0; i < 5; i++) {
                backend.graves().save(TestStorage.grave());
            }
            backend.flush().join();
        }
        try (var files = Files.list(this.data("").toPath())) {
            assertFalse(files.anyMatch(p -> p.getFileName().toString().endsWith(".tmp")));
        }
    }

    /** Files written by oGraves 1.0/1.1 (format 1): upgraded after a backup, every grave kept, its contents become its snapshot. */
    @Test
    void format1IsUpgradedAfterABackup() throws Exception {
        final String id = UUID.randomUUID().toString();
        final String owner = UUID.randomUUID().toString();
        Files.createDirectories(this.data("").toPath());
        Files.writeString(this.data("meta.yml").toPath(), "format-version: 1\nnext-loot-id: 1\nnext-notification-id: 1\n");
        Files.writeString(this.data("graves.yml").toPath(), id + """
            :
              owner: %s
              owner-name: Steve
              world: %s
              world-name: world
              x: 1
              y: 64
              z: 2
              style: wall
              placed-base: minecraft:stone_brick_wall[up=true]
              original-base: minecraft:air
              original-head: minecraft:air
              contents: AQAA
              xp: 9
              created-at: 100
              expires-at: 200
              state: expired
              placed: false
              warned: true
              trusted: ''
            """.formatted(owner, UUID.randomUUID()), StandardCharsets.UTF_8);
        try (StorageBackend backend = this.open()) {
            final GraveRecord grave = backend.graves().find(UUID.fromString(id)).join();
            assertEquals("expired", grave.state());
            assertEquals(java.util.Arrays.toString(grave.contents()), java.util.Arrays.toString(grave.snapshot()), "snapshot = contents");
            assertEquals(9, grave.snapshotXp());
            assertEquals(0L, grave.finishedAt());
            assertEquals("", grave.finishedBy());
            assertEquals(null, grave.finishedById());
            assertEquals(1, backend.graves().findLive().join().size());
        }
        assertEquals(2, YamlConfiguration.loadConfiguration(this.data("meta.yml")).getInt("format-version"));
        assertEquals("AQAA", YamlConfiguration.loadConfiguration(this.data("graves.yml")).getString(id + ".snapshot"), "written out");
        final File[] backups = new File(this.folder, "backups").listFiles((dir, name) -> name.startsWith("yaml-format-v1-"));
        assertTrue(backups != null && backups.length == 1, "backed up first");
        assertTrue(new File(backups[0], "graves.yml").isFile());
    }
}
