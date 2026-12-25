package de.drhadrian.oGraves.grave;

import de.drhadrian.oGraves.command.Permissions;
import de.drhadrian.oGraves.command.StorageCommands;
import de.drhadrian.oGraves.storage.GraveRecord;
import de.drhadrian.oGraves.storage.StorageBackend;
import de.drhadrian.oGraves.storage.StorageBackends;
import de.drhadrian.oGraves.storage.StorageManager;
import de.drhadrian.oGraves.storage.StorageSettings;
import de.drhadrian.oGraves.storage.StorageType;
import de.drhadrian.oGraves.support.PluginTestBase;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Audit probes for PR #8: each states the wanted behaviour; a failure proves a finding. Never merged. */
class AuditPr8Test extends PluginTestBase {

    private PlayerMock owner;
    private PlayerMock staff;
    private PlayerMock admin;
    private Grave grave;

    @BeforeEach
    void setUpGrave() {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                this.world.loadChunk(x, z);
            }
        }
        this.owner = this.server.addPlayer("Owner");
        this.owner.addAttachment(this.plugin, Permissions.LOOT, true);
        this.owner.teleport(new Location(this.world, 0.5, 5, 0.5));
        this.staff = this.server.addPlayer("Staff");
        this.staff.addAttachment(this.plugin, Permissions.OPEN, true);
        this.staff.addAttachment(this.plugin, Permissions.RESTORE, true);
        this.admin = this.server.addPlayer("Admin");
        this.admin.addAttachment(this.plugin, Permissions.STORAGE, true);
        this.server.getPluginManager().callEvent(new PlayerDeathEvent(this.owner, DamageSource.builder(DamageType.GENERIC).build(),
            new ArrayList<>(List.of(new ItemStack(Material.DIAMOND, 3), new ItemStack(Material.BREAD, 5))), 7, Component.text("died"), true));
        this.grave = this.service().registry().all().iterator().next();
        assertEquals(Material.DIAMOND, this.grave.items().getFirst().item().getType());
    }

    // ------------------------------------------------------------------ helpers

    private StorageManager storage() {
        return this.service().storage();
    }

    /** Ticks until {@code done} (at most 30 s). */
    private void ticksUntil(final BooleanSupplier done, final String what) {
        final long deadline = System.currentTimeMillis() + 30_000;
        while (!done.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError("not reached within 30 s: " + what);
            }
            this.server.getScheduler().performOneTick();
            sleep();
        }
    }

    private static void sleep() {
        try {
            Thread.sleep(5);
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    /** Ticks of one second: the grave service runs once a second, on the global thread. */
    private static final int SECOND = 21;

    private void ticks(final int count) {
        for (int i = 0; i < count; i++) {
            this.server.getScheduler().performOneTick();
        }
    }

    private static Object call(final Object target, final String name, final Class<?>[] types, final Object... args)
        throws ReflectiveOperationException {
        final Method method = target.getClass().getDeclaredMethod(name, types);
        method.setAccessible(true);
        try {
            return method.invoke(target, args);
        } catch (final InvocationTargetException e) {
            if (e.getCause() instanceof final RuntimeException runtime) {
                throw runtime;
            }
            throw e;
        }
    }

    /** Runs {@code task} on a thread that owns no region and waits for it. */
    private static void elsewhere(final ThrowingRunnable task) throws Exception {
        CompletableFuture.runAsync(() -> {
            try {
                task.run();
            } catch (final Exception e) {
                throw new IllegalStateException(e);
            }
        }).get(10, TimeUnit.SECONDS);
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    /**
     * The staff member takes the diamonds from a menu while not on their own thread: they leave the
     * grave (saved) and are handed to the staff member's thread, where they arrive on the next tick.
     */
    private void takeDiamondsFromAfar() throws Exception {
        final ItemStack shown = this.grave.items().getFirst().item().clone();
        elsewhere(() -> call(this.service(), "handOverFromMenu",
            new Class<?>[]{Player.class, Grave.class, int.class, ItemStack.class, GraveService.LootKind.class},
            this.staff, this.grave, 0, shown, GraveService.LootKind.STAFF));
        assertTrue(this.grave.handingOver(), "on its way");
        assertEquals(0, this.inGrave(Material.DIAMOND), "out of the grave");
    }

    /** A staff restore to the owner while not on the owner's thread: everything leaves the grave and arrives on the next tick. */
    private void restoreFromAfar() throws Exception {
        elsewhere(() -> call(this.service(), "restoreNow", new Class<?>[]{org.bukkit.command.CommandSender.class, Grave.class, Player.class},
            this.staff, this.grave, this.owner));
        assertTrue(this.grave.handingOver(), "on its way");
    }

    /** Starts a hand-over of the diamonds that never arrives by itself (MockBukkit can't hold one back otherwise). */
    private void startDiamondHandOver() throws ReflectiveOperationException {
        final List<GraveItem> rest = new ArrayList<>(this.grave.items());
        final GraveItem diamonds = rest.removeFirst();
        call(this.service(), "startHandOver", new Class<?>[]{Grave.class, List.class, List.class, int.class},
            this.grave, rest, List.of(diamonds), this.grave.xp());
        assertTrue(this.grave.handingOver());
    }

    /** What "the player left" does: every hand-over still on its way goes back into its grave. */
    private void returnEveryHandOver() throws ReflectiveOperationException {
        final Field field = GraveService.class.getDeclaredField("handOvers");
        field.setAccessible(true);
        final Map<?, ?> handOvers = (Map<?, ?>) field.get(this.service());
        for (final Object handOver : List.copyOf(handOvers.values())) {
            call(this.service(), "returnHandOver", new Class<?>[]{handOver.getClass(), int.class}, handOver, 0);
        }
    }

    private void fillInventory(final PlayerMock player) {
        for (int slot = 0; slot < GraveItem.RESTORABLE_SLOTS; slot++) {
            player.getInventory().setItem(slot, new ItemStack(Material.COBBLESTONE, 64));
        }
    }

    private int inGrave(final Material type) {
        return count(this.grave.items(), type);
    }

    private static int count(final List<GraveItem> items, final Material type) {
        return items.stream().filter(i -> i.item().getType() == type).mapToInt(i -> i.item().getAmount()).sum();
    }

    private static int count(final PlayerMock player, final Material type) {
        int total = 0;
        for (final ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && stack.getType() == type) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    private static int count(final GraveRecord record, final Material type) {
        return count(GraveItems.decode(record.contents()), type);
    }

    /** The grave as the active storage has it now. */
    private GraveRecord storedNow() {
        this.storage().backend().flush().join();
        return this.storage().graves().find(this.grave.id()).join();
    }

    private void stop() {
        this.server.getPluginManager().disablePlugin(this.plugin);
    }

    /** After {@link #stop()}: the grave as the next start would read it from the configured storage. */
    private GraveRecord storedAfterStop() {
        final StorageSettings settings = StorageSettings.load(this.plugin.getConfig(), this.plugin.getDataFolder(), this.plugin.getSLF4JLogger());
        try (StorageBackend backend = StorageBackends.create(settings.type(), settings, this.plugin.getSLF4JLogger(), true)) {
            backend.open().join();
            return backend.graves().find(this.grave.id()).join();
        }
    }

    /** Today's action log file (complete once the plugin is disabled). */
    private String actionLog() throws IOException {
        final Path file = this.plugin.getDataFolder().toPath().resolve("logs").resolve(LocalDate.now(ZoneId.systemDefault()) + ".log");
        return Files.isRegularFile(file) ? Files.readString(file) : "";
    }

    private static String lineWith(final String log, final String action) {
        return log.lines().filter(l -> l.contains(" oGraves " + action + " ")).findFirst()
            .orElseThrow(() -> new AssertionError("no " + action + " line in:\n" + log));
    }

    private StorageCommands migrations() {
        return field(this.plugin, "migrations", StorageCommands.class);
    }

    /** Starts a real migration from SQLite (active) to YAML and ticks until its write freeze began. */
    private void startMigrationToYaml() {
        this.migrations().migrate(this.admin, StorageType.SQLITE, StorageType.YAML, false);
        this.ticksUntil(() -> this.storage().state() == StorageManager.State.MIGRATING, "the migration froze writes");
    }

    /** A reload that reconnects to the same storage (as after the storage couldn't be reached) and reads every grave again. */
    private void startReconnectingReload() {
        this.storage().lock("test: unreachable");
        this.plugin.reloadStorage(false);
        assertTrue(this.storage().reopening(), "reconnecting");
    }


    private void backDuringAMigrationToYaml() throws Exception {
        this.startDiamondHandOver();
        this.startMigrationToYaml();
        this.returnEveryHandOver();
        this.ticksUntil(() -> this.storage().writable(), "the migration ended");
    }

    private void assertNotLostSilently(final GraveRecord stored) throws IOException {
        assertTrue(count(stored, Material.DIAMOND) == 3 || this.actionLog().contains("GRAVE_NOT_SAVED"),
            "diamonds neither in the storage used next (" + count(stored, Material.DIAMOND) + ") nor in the log");
    }

    /** P1: the server stops right after "switch now", while the new storage is still being opened. */
    @Test
    void p1StopRightAfterSwitchNow() throws Exception {
        this.backDuringAMigrationToYaml();
        this.ticks(SECOND);
        this.plugin.configFile().set("storage.type", "yaml");
        this.plugin.reload();
        this.stop();
        this.assertNotLostSilently(this.storedAfterStop());
    }

    /** P1b: the same, but the other storage is open and its graves are being read. */
    @Test
    void p1bStopWhileSwitchNowReads() throws Exception {
        this.backDuringAMigrationToYaml();
        this.ticks(SECOND);
        this.plugin.configFile().set("storage.type", "yaml");
        this.plugin.reload();
        this.ticksUntil(() -> this.storage().state() == StorageManager.State.MIGRATING, "reading");
        this.stop();
        this.assertNotLostSilently(this.storedAfterStop());
    }

    /** P2: the grave is saved for another reason before the once-a-second pass; then "switch now". */
    @Test
    void p2AnotherSaveBeforeTheTickThenSwitchNow() throws Exception {
        this.owner.addAttachment(this.plugin, Permissions.TRUST, true);
        this.backDuringAMigrationToYaml();
        assertEquals(1, field(this.service(), "unsaved", Map.class).size(), "precondition: not saved by the tick yet");
        assertTrue(this.service().trust(this.owner, this.grave, this.staff.getUniqueId(), "Staff"));
        this.ticks(SECOND);
        this.plugin.configFile().set("storage.type", "yaml");
        this.plugin.reload();
        awaitGravesLoaded(this.server, this.storage());
        assertEquals(3, count(this.service().registry().byId(this.grave.id()).items(), Material.DIAMOND), "in the storage used now");
    }

    /** P3: a migration replaced the active data, reconnecting fails, a later reload works: the replaced data must stay. */
    @Test
    void p3ReplacedDataSurvivesAFailedReconnect() throws Exception {
        this.startDiamondHandOver();
        assertTrue(this.storage().freeze());
        this.returnEveryHandOver();
        this.storage().unfreeze();
        final StorageSettings settings = this.storage().settings();
        final Path db = settings.sqliteFile().toPath();
        // what the migration put there: this grave with one emerald
        final List<GraveItem> items = this.grave.items();
        this.grave.items(List.of(new GraveItem(0, new ItemStack(Material.EMERALD, 1))));
        final GraveRecord replaced = this.grave.record();
        this.grave.items(items);
        this.storage().backend().flush().join();
        for (final String end : List.of("", "-wal", "-shm")) {
            Files.deleteIfExists(db.resolveSibling("graves.db" + end));
        }
        Files.writeString(db, "this is not a database, so opening it fails. ".repeat(200));
        this.plugin.reloadStorage(true); // what the end of a migration into the active storage does
        this.ticksUntil(() -> !this.storage().reopening(), "reconnect failed");
        assertTrue(this.storage().locked(), "precondition: locked");
        for (final String end : List.of("", "-wal", "-shm")) {
            Files.deleteIfExists(db.resolveSibling("graves.db" + end));
        }
        try (StorageBackend backend = StorageBackends.create(StorageType.SQLITE, settings, this.plugin.getSLF4JLogger(), false)) {
            backend.open().join();
            backend.graves().save(replaced);
            backend.flush().join();
        }
        this.plugin.reloadStorage(false); // the admin reloads
        awaitGravesLoaded(this.server, this.storage());
        this.ticks(SECOND);
        assertEquals(1, count(this.storedNow(), Material.EMERALD), "the data the migration put there is still there");
        assertEquals(0, count(this.storedNow(), Material.DIAMOND), "no old data written over it");
    }

    /** P4: items come back on a region thread while the reload swaps the graves in (called from inside apply). */
    @Test
    void p4ItemsComeBackWhileTheReloadSwapsTheGravesIn() throws Exception {
        this.startDiamondHandOver();
        this.startReconnectingReload();
        final boolean[] done = new boolean[1];
        this.plugin.onHideAll = () -> {
            if (!done[0]) {
                done[0] = true;
                try {
                    System.out.println("P4 storage state inside apply: " + this.storage().state());
                    this.returnEveryHandOver();
                } catch (final ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
        };
        awaitGravesLoaded(this.server, this.storage());
        assertTrue(done[0], "precondition: the hook ran");
        this.ticks(SECOND);
        final Grave loaded = this.service().registry().byId(this.grave.id());
        System.out.println("P4 loaded " + count(loaded.items(), Material.DIAMOND) + " stored " + count(this.storedNow(), Material.DIAMOND));
        this.service().save(loaded); // any later save (warning, trust, expiry)
        System.out.println("P4 stored after the next save " + count(this.storedNow(), Material.DIAMOND));
        assertEquals(3, count(loaded.items(), Material.DIAMOND), "the diamonds are in the loaded grave");
    }

    /** P5: a restore from the history whose items arrive while the storage is locked must still be logged. */
    @Test
    void p5RestoreFromHistoryWhileLocked() throws Exception {
        this.service().quickLoot(this.owner, this.grave);
        this.ticks(3);
        final GraveRecord record = this.storedNow();
        assertEquals("looted", record.state());
        this.owner.getInventory().clear();
        elsewhere(() -> this.service().restoreFinished(this.staff, record, this.owner));
        this.storage().lock("test: reconnecting");
        try {
            this.ticks(3);
        } catch (final RuntimeException e) {
            System.out.println("P5 threw " + e);
        }
        assertEquals(3, count(this.owner, Material.DIAMOND), "precondition: given");
        this.stop();
        assertTrue(this.actionLog().contains("GRAVE_RESTORED"), "items were given, but no log line says so");
    }
}
