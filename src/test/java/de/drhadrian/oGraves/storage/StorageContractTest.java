package de.drhadrian.oGraves.storage;

import de.drhadrian.oGraves.storage.TestStorage.Variant;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.File;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletionException;

import static de.drhadrian.oGraves.storage.TestStorage.assertSameRecord;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One contract, every backend: YAML, SQLite, MariaDB, MySQL (the last two skipped without a server). */
class StorageContractTest {

    @TempDir
    File folder;

    private final String prefix = TestStorage.uniquePrefix();

    private StorageBackend open(final Variant variant) {
        return TestStorage.open(variant, this.folder, this.prefix);
    }

    @ParameterizedTest
    @EnumSource(Variant.class)
    void savedGravesLoadUnchanged(final Variant variant) {
        try (StorageBackend backend = this.open(variant)) {
            final GraveRecord full = TestStorage.grave();
            final GraveRecord expired = TestStorage.expiredGrave();
            backend.graves().save(full);
            backend.graves().save(expired);
            final List<GraveRecord> loaded = backend.graves().findAll().join();
            assertEquals(2, loaded.size());
            for (final GraveRecord r : loaded) {
                assertSameRecord(RecordType.GRAVES, r.id().equals(full.id()) ? full : expired, r);
            }
            assertEquals(2, backend.graves().count().join());
        }
    }

    @ParameterizedTest
    @EnumSource(Variant.class)
    void savingAgainReplacesAndDeleteRemoves(final Variant variant) {
        try (StorageBackend backend = this.open(variant)) {
            final GraveRecord grave = TestStorage.grave();
            backend.graves().save(grave);
            final GraveRecord changed = new GraveRecord(grave.id(), grave.owner(), "Renamed", grave.world(), grave.worldName(), grave.x(),
                grave.y(), grave.z(), grave.style(), grave.placedBase(), grave.originalBase(), grave.originalHead(), new byte[]{9},
                0, grave.createdAt(), grave.expiresAt() + 1, "expired", false, true, "", grave.snapshot(), grave.snapshotXp(), 0L, "", null);
            backend.graves().save(changed);
            final List<GraveRecord> loaded = backend.graves().findAll().join();
            assertEquals(1, loaded.size());
            assertSameRecord(RecordType.GRAVES, changed, loaded.getFirst());
            backend.graves().delete(grave.id());
            assertTrue(backend.graves().findAll().join().isEmpty());
        }
    }

    @ParameterizedTest
    @EnumSource(Variant.class)
    void dataSurvivesReopening(final Variant variant) {
        final GraveRecord grave = TestStorage.grave();
        final UUID owner = UUID.randomUUID();
        try (StorageBackend backend = this.open(variant)) {
            backend.graves().save(grave);
            backend.loots().add(TestStorage.loot(owner, UUID.randomUUID(), 5));
            backend.notifications().add(owner, "hello");
        }
        try (StorageBackend backend = this.open(variant)) {
            assertSameRecord(RecordType.GRAVES, grave, backend.graves().findAll().join().getFirst());
            assertEquals(1, backend.loots().ofPlayer(owner, 1, 10).join().size());
            assertEquals(List.of("hello"), backend.notifications().take(owner).join());
            // ids keep counting after a restart
            backend.loots().add(TestStorage.loot(owner, UUID.randomUUID(), 6));
            final List<LootRecord> log = backend.loots().ofPlayer(owner, 1, 10).join();
            assertEquals(2, log.size());
            assertTrue(log.get(0).id() > log.get(1).id(), "newest first, new id is larger");
        }
    }

    @ParameterizedTest
    @EnumSource(Variant.class)
    void lootLogFindsOwnerAndLooterNewestFirstAndPages(final Variant variant) {
        try (StorageBackend backend = this.open(variant)) {
            final UUID owner = UUID.randomUUID();
            final UUID looter = UUID.randomUUID();
            for (int i = 0; i < 25; i++) {
                backend.loots().add(TestStorage.loot(owner, looter, 1_000L * i));
            }
            backend.loots().add(TestStorage.loot(UUID.randomUUID(), UUID.randomUUID(), 5));
            final List<LootRecord> first = backend.loots().ofPlayer(owner, 1, 10).join();
            assertEquals(10, first.size());
            assertEquals(24_000L, first.getFirst().time());
            assertEquals(5, backend.loots().ofPlayer(owner, 3, 10).join().size());
            assertEquals(0, backend.loots().ofPlayer(owner, 4, 10).join().size());
            assertEquals(25, backend.loots().ofPlayer(looter, 1, 100).join().size(), "found as looter too");
            final LootRecord entry = first.getLast();
            assertEquals("trusted", entry.kind());
            assertEquals("Lööter", entry.looterName());
            assertEquals(16, entry.itemCount());
            assertEquals(5, entry.xp());
            assertEquals(26, backend.loots().count().join());
        }
    }

    @ParameterizedTest
    @EnumSource(Variant.class)
    void notificationsAreDeliveredOnceInOrder(final Variant variant) {
        try (StorageBackend backend = this.open(variant)) {
            final UUID player = UUID.randomUUID();
            backend.notifications().add(player, "first");
            backend.notifications().add(player, "second");
            backend.notifications().add(UUID.randomUUID(), "someone else");
            assertEquals(List.of("first", "second"), backend.notifications().take(player).join());
            assertEquals(List.of(), backend.notifications().take(player).join());
            assertEquals(1, backend.notifications().count().join());
        }
    }

    @ParameterizedTest
    @EnumSource(Variant.class)
    void emptyStorageCountsZeroAndPings(final Variant variant) {
        try (StorageBackend backend = this.open(variant)) {
            assertTrue(backend.isEmpty().join());
            assertFalse(backend.ping().join().isNegative());
            assertEquals(1, backend.formatVersion());
        }
    }

    @ParameterizedTest
    @EnumSource(Variant.class)
    void readOnlyBackendNeverWrites(final Variant variant) {
        try (StorageBackend writer = this.open(variant)) {
            writer.graves().save(TestStorage.grave());
        }
        try (StorageBackend reader = TestStorage.create(variant, this.folder, this.prefix, true)) {
            reader.open().join();
            assertEquals(1, reader.graves().findAll().join().size());
            assertThrows(CompletionException.class, () -> reader.graves().save(TestStorage.grave()).join());
        }
    }
}
