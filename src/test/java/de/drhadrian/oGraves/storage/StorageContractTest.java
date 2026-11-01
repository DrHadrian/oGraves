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
            assertEquals(2, backend.formatVersion());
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

    @ParameterizedTest
    @EnumSource(Variant.class)
    void finishedGravesAreHistoryReadOnDemand(final Variant variant) {
        try (StorageBackend backend = this.open(variant)) {
            final UUID owner = UUID.randomUUID();
            final GraveRecord live = TestStorage.grave();
            final GraveRecord older = TestStorage.lootedGrave(owner, 1_000_000L);
            final GraveRecord newer = TestStorage.lootedGrave(owner, 2_000_000L);
            backend.graves().save(live);
            backend.graves().save(older);
            backend.graves().save(newer);

            final List<GraveRecord> loaded = backend.graves().findLive().join();
            assertEquals(1, loaded.size(), "only active and expired graves are loaded on start");
            assertEquals(live.id(), loaded.getFirst().id());
            assertSameRecord(RecordType.GRAVES, older, backend.graves().find(older.id()).join());
            assertEquals(null, backend.graves().find(UUID.randomUUID()).join());

            assertEquals(List.of(newer.id(), older.id()), backend.graves().ofOwner(owner, 1, 10).join().stream().map(GraveRecord::id).toList(),
                "newest first");
            assertEquals(List.of(older.id()), backend.graves().ofOwner(owner, 2, 1).join().stream().map(GraveRecord::id).toList(), "paged");
            assertEquals(2, backend.graves().countOfOwner(owner).join());
            assertEquals(0, backend.graves().countOfOwner(UUID.randomUUID()).join());

            // finished 60s after creation: older at 1_060_000, newer at 2_060_000
            assertEquals(1, backend.graves().deleteFinishedBefore(1_500_000L).join());
            assertEquals(null, backend.graves().find(older.id()).join());
            assertTrue(backend.graves().find(newer.id()).join() != null);
            assertEquals(1, backend.graves().deleteFinishedBefore(Long.MAX_VALUE - 1).join(), "the newer one goes too");
            assertTrue(backend.graves().find(live.id()).join() != null, "an active grave is never deleted as history");
        }
    }

    @ParameterizedTest
    @EnumSource(Variant.class)
    void theSnapshotAndWhoFinishedItSurviveARestart(final Variant variant) {
        final GraveRecord looted = TestStorage.lootedGrave(UUID.randomUUID(), 5L);
        try (StorageBackend backend = this.open(variant)) {
            backend.graves().save(looted).join();
        }
        try (StorageBackend backend = this.open(variant)) {
            final GraveRecord loaded = backend.graves().find(looted.id()).join();
            assertSameRecord(RecordType.GRAVES, looted, loaded);
            assertEquals("Lööter", loaded.finishedBy());
            assertEquals(looted.finishedById(), loaded.finishedById());
            assertEquals(12, loaded.snapshotXp());
            assertTrue(loaded.finished());
        }
    }

    @ParameterizedTest
    @EnumSource(Variant.class)
    void oldLootEntriesAreDeleted(final Variant variant) {
        try (StorageBackend backend = this.open(variant)) {
            final UUID owner = UUID.randomUUID();
            for (int i = 1; i <= 5; i++) {
                backend.loots().add(TestStorage.loot(owner, UUID.randomUUID(), i * 1000L));
            }
            assertEquals(3, backend.loots().deleteOlderThan(3500L).join());
            final List<LootRecord> left = backend.loots().ofPlayer(owner, 1, 10).join();
            assertEquals(List.of(5000L, 4000L), left.stream().map(LootRecord::time).toList());
            assertEquals(0, backend.loots().deleteOlderThan(3500L).join());
        }
    }
}
