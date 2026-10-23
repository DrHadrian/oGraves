package de.drhadrian.oGraves.storage;

import de.drhadrian.oGraves.storage.TestStorage.Variant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Cross-migration in all six directions (YAML, SQLite, MySQL/MariaDB), including failures. */
class StorageMigratorTest {

    @TempDir
    File folder;

    private final String prefix = TestStorage.uniquePrefix();

    /** Every direction; the ones involving MySQL run against MariaDB and MySQL. */
    static Stream<Arguments> directions() {
        final List<Arguments> out = new ArrayList<>();
        final StorageType[] types = StorageType.values();
        for (final StorageType from : types) {
            for (final StorageType to : types) {
                if (from == to) {
                    continue;
                }
                if (from == StorageType.MYSQL || to == StorageType.MYSQL) {
                    out.add(Arguments.of(from, to, Variant.MARIADB));
                    out.add(Arguments.of(from, to, Variant.MYSQL));
                } else {
                    out.add(Arguments.of(from, to, Variant.SQLITE));
                }
            }
        }
        return out.stream();
    }

    private StorageBackend open(final StorageType type, final Variant server, final boolean readOnly) {
        final StorageBackend backend = StorageBackends.create(type, TestStorage.settings(type, this.folder, server, this.prefix),
            TestStorage.logger(), readOnly);
        backend.open().join();
        return backend;
    }

    private record Data(List<GraveRecord> graves, int loots, int notifications) {
    }

    /** Fills a backend with a bit of everything. */
    private static Data fill(final StorageBackend backend, final int loots) {
        final List<GraveRecord> graves = List.of(TestStorage.grave(), TestStorage.expiredGrave(), TestStorage.grave());
        graves.forEach(backend.graves()::save);
        final UUID owner = UUID.randomUUID();
        for (int i = 0; i < loots; i++) {
            backend.loots().add(TestStorage.loot(owner, UUID.randomUUID(), 1_000L * i));
        }
        backend.notifications().add(owner, "expired");
        backend.notifications().add(owner, "looted");
        backend.flush().join();
        return new Data(graves, loots, 2);
    }

    private static void assertSameData(final StorageBackend source, final StorageBackend target) {
        for (final RecordType<?> type : RecordType.ALL) {
            assertSameType(source, target, type);
        }
    }

    private static <R> void assertSameType(final StorageBackend source, final StorageBackend target, final RecordType<R> type) {
        final long count = source.count(type).join();
        assertEquals(count, target.count(type).join(), type.name());
        final List<R> a = source.read(type, 0, (int) count + 1).join();
        final List<R> b = target.read(type, 0, (int) count + 1).join();
        assertEquals(a.size(), b.size(), type.name());
        for (final R record : a) {
            final R partner = b.stream().filter(r -> type.key(r).equals(type.key(record))).findFirst().orElseThrow();
            TestStorage.assertSameRecord(type, record, partner);
        }
    }

    @ParameterizedTest(name = "{0} -> {1} ({2})")
    @MethodSource("directions")
    void copiesEverythingAndLeavesTheSourceAlone(final StorageType from, final StorageType to, final Variant server) throws Exception {
        try (StorageBackend writer = this.open(from, server, false)) {
            fill(writer, 7);
        }
        try (StorageBackend source = this.open(from, server, true); StorageBackend target = this.open(to, server, false)) {
            final StorageMigrator.Result result = new StorageMigrator(TestStorage.logger()).migrate(source, target, (d, t) -> { }, () -> false);
            assertEquals(3 + 7 + 2, result.total());
            assertSameData(source, target);
        }
        try (StorageBackend source = this.open(from, server, true)) {
            assertEquals(3, source.graves().count().join(), "the source is untouched");
        }
    }

    @ParameterizedTest(name = "{0} -> {1} ({2})")
    @MethodSource("directions")
    void replacesExistingTargetData(final StorageType from, final StorageType to, final Variant server) throws Exception {
        try (StorageBackend writer = this.open(from, server, false)) {
            fill(writer, 2);
        }
        try (StorageBackend target = this.open(to, server, false)) {
            target.graves().save(TestStorage.grave());
            target.loots().add(TestStorage.loot(UUID.randomUUID(), UUID.randomUUID(), 1));
            target.flush().join();
        }
        try (StorageBackend source = this.open(from, server, true); StorageBackend target = this.open(to, server, false)) {
            final StorageMigrator.Result result = new StorageMigrator(TestStorage.logger()).migrate(source, target, (d, t) -> { }, () -> false);
            assertTrue(!result.backup().startsWith("not needed"), "the old target data was backed up: " + result.backup());
            assertSameData(source, target);
        }
    }

    @Test
    void emptySourceEmptiesNothingAndNeedsNoBackup() throws Exception {
        try (StorageBackend source = this.open(StorageType.YAML, Variant.SQLITE, true);
             StorageBackend target = this.open(StorageType.SQLITE, Variant.SQLITE, false)) {
            final StorageMigrator.Result result = new StorageMigrator(TestStorage.logger()).migrate(source, target, (d, t) -> { }, () -> false);
            assertEquals(0, result.total());
            assertTrue(result.backup().startsWith("not needed"));
            assertTrue(target.isEmpty().join());
        }
    }

    @Test
    void largeDataIsCopiedInBatches() throws Exception {
        try (StorageBackend writer = this.open(StorageType.SQLITE, Variant.SQLITE, false)) {
            fill(writer, 1_234);
        }
        final AtomicInteger progressCalls = new AtomicInteger();
        try (StorageBackend source = this.open(StorageType.SQLITE, Variant.SQLITE, true);
             StorageBackend target = this.open(StorageType.YAML, Variant.SQLITE, false)) {
            final StorageMigrator.Result result = new StorageMigrator(TestStorage.logger(), 100)
                .migrate(source, target, (d, t) -> progressCalls.incrementAndGet(), () -> false);
            assertEquals(3 + 1_234 + 2, result.total());
            assertTrue(progressCalls.get() >= 13, "progress per batch");
            assertSameData(source, target);
        }
    }

    @Test
    void cancellingRollsTheTargetBack() throws Exception {
        try (StorageBackend writer = this.open(StorageType.YAML, Variant.SQLITE, false)) {
            fill(writer, 300);
        }
        try (StorageBackend target = this.open(StorageType.SQLITE, Variant.SQLITE, false)) {
            target.graves().save(TestStorage.grave());
            target.flush().join();
        }
        final AtomicInteger batches = new AtomicInteger();
        try (StorageBackend source = this.open(StorageType.YAML, Variant.SQLITE, true);
             StorageBackend target = this.open(StorageType.SQLITE, Variant.SQLITE, false)) {
            assertThrows(StorageException.class, () -> new StorageMigrator(TestStorage.logger(), 50)
                .migrate(source, target, (d, t) -> batches.incrementAndGet(), () -> batches.get() >= 2));
            assertEquals(1, target.graves().count().join(), "the target is back to what it had");
            assertEquals(0, target.loots().count().join());
        }
        try (StorageBackend source = this.open(StorageType.YAML, Variant.SQLITE, true)) {
            assertEquals(300, source.loots().count().join(), "the source is untouched");
        }
    }

    @Test
    void cancellingAYamlTargetRestoresItsFiles() throws Exception {
        try (StorageBackend writer = this.open(StorageType.SQLITE, Variant.SQLITE, false)) {
            fill(writer, 300);
        }
        final GraveRecord existing = TestStorage.grave();
        try (StorageBackend target = this.open(StorageType.YAML, Variant.SQLITE, false)) {
            target.graves().save(existing);
            target.flush().join();
        }
        final AtomicInteger batches = new AtomicInteger();
        try (StorageBackend source = this.open(StorageType.SQLITE, Variant.SQLITE, true);
             StorageBackend target = this.open(StorageType.YAML, Variant.SQLITE, false)) {
            assertThrows(StorageException.class, () -> new StorageMigrator(TestStorage.logger(), 50)
                .migrate(source, target, (d, t) -> batches.incrementAndGet(), () -> batches.get() >= 2));
        }
        try (StorageBackend target = this.open(StorageType.YAML, Variant.SQLITE, false)) {
            final List<GraveRecord> graves = target.graves().findAll().join();
            assertEquals(1, graves.size());
            TestStorage.assertSameRecord(RecordType.GRAVES, existing, graves.getFirst());
        }
    }
}
