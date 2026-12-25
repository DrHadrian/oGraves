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

/**
 * Items on their way from a grave to a player (Folia: they arrive a tick later, on the player's
 * thread) that come back while the storage refuses writes: during a migration, during a reload that
 * reconnects and reads the graves again, or when the server stops meanwhile. They must reach the
 * storage as soon as that is safe, or be written into the log for staff, and never be doubled.
 *
 * <p>MockBukkit runs every region on its one main thread, so a delivery normally arrives at once.
 * To get one that waits for the next tick, as on Folia, the take or restore is started on a plain
 * background thread (where the player isn't owned). Where even that can't be timed against a
 * freeze, the hand-over is started or ended through the service's private methods; each test says
 * which. Real Folia timing still needs the in-game test plan.
 */
class UnsavedGravesTest extends PluginTestBase {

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

    // ------------------------------------------------------------------ the server stops

    /**
     * The server stops while a migration runs. oGraves can't see where the migration copies to or
     * whether it already replaced the active data, so it writes nothing and logs the items instead.
     */
    @Test
    void theServerStopsDuringAMigration() throws Exception {
        this.startDiamondHandOver(); // still on its way when the server stops
        this.startMigrationToYaml();

        this.stop();

        final GraveRecord stored = this.storedAfterStop();
        assertEquals(0, count(stored, Material.DIAMOND), "nothing written into a storage a migration may be copying or replacing");
        assertEquals(5, count(stored, Material.BREAD));
        final String line = lineWith(this.actionLog(), "GRAVE_NOT_SAVED");
        assertTrue(line.contains("grave=" + this.grave.id()), line);
        assertTrue(line.contains("owner=Owner owner-uuid=" + this.owner.getUniqueId()), line);
        assertTrue(line.contains("world=world x=0 y=5 z=0"), line);
        assertTrue(line.contains("reason=migration"), line);
        // everything the grave holds, for staff (what came back is listed after the rest)
        assertTrue(line.contains("3x minecraft:diamond") && line.contains("5x minecraft:bread"), line);
        assertTrue(line.contains("xp=7"), line);
        assertEquals(0, count(this.staff, Material.DIAMOND), "nothing doubled");
    }

    /** The server stops while a reload reads the graves from the storage it reconnected to: the returned items are saved. */
    @Test
    void theServerStopsDuringAReload() throws Exception {
        this.startDiamondHandOver();
        this.startReconnectingReload();
        this.ticksUntil(() -> this.storage().state() == StorageManager.State.MIGRATING, "the reload froze writes to read the graves");

        this.stop();

        final GraveRecord stored = this.storedAfterStop();
        assertEquals(3, count(stored, Material.DIAMOND), "the diamonds are back in the stored grave");
        assertEquals(5, count(stored, Material.BREAD), "nothing doubled");
        assertEquals(7, stored.xp());
        assertFalse(this.actionLog().contains("GRAVE_NOT_SAVED"), "saved, so nothing for staff to do");
    }

    /** The server stops while a reload still connects: there is no storage to write to, so the items go into the log. */
    @Test
    void theServerStopsWhileAReloadReconnects() throws Exception {
        this.startDiamondHandOver();
        this.startReconnectingReload(); // no tick: still connecting

        this.stop();

        final GraveRecord stored = this.storedAfterStop();
        assertEquals(0, count(stored, Material.DIAMOND), "nothing written");
        final String line = lineWith(this.actionLog(), "GRAVE_NOT_SAVED");
        assertTrue(line.contains("reason=storage-unavailable"), line);
        assertTrue(line.contains("3x minecraft:diamond"), line);
    }

    // ------------------------------------------------------------------ during the freeze, then later

    /** The staff member leaves while writes are frozen; once the freeze ends the grave is saved, so a normal restart has the items. */
    @Test
    void aPlayerLeavesDuringTheFreezeThenANormalRestart() throws Exception {
        this.startDiamondHandOver();
        assertTrue(this.storage().freeze(), "the write freeze a migration starts with");
        this.staff.disconnect();
        this.returnEveryHandOver(); // what the player's scheduler does when they left (MockBukkit never does)
        assertEquals(3, this.inGrave(Material.DIAMOND), "the diamonds came back into the grave");
        assertEquals(3, this.inGrave(Material.DIAMOND));
        assertEquals(0, count(this.storedNow(), Material.DIAMOND), "not saved yet: writes are frozen");

        this.storage().unfreeze(); // the migration ended
        this.ticks(SECOND); // the grave service runs once a second
        this.stop(); // a normal restart

        final GraveRecord stored = this.storedAfterStop();
        assertEquals(3, count(stored, Material.DIAMOND), "saved once writes were allowed again");
        assertEquals(5, count(stored, Material.BREAD));
        assertEquals(7, stored.xp());
        assertEquals(0, count(this.staff, Material.DIAMOND), "nothing doubled");
        assertFalse(this.actionLog().contains("GRAVE_NOT_SAVED"));
    }

    /** The inventory is full when the items arrive during a reload; the graves read again must not drop them. */
    @Test
    void theInventoryIsFullDuringTheFreezeThenAReload() throws Exception {
        this.takeDiamondsFromAfar();
        this.fillInventory(this.staff);
        this.startReconnectingReload();

        awaitGravesLoaded(this.server, this.storage());

        final Grave loaded = this.service().registry().byId(this.grave.id());
        assertNotNull(loaded, "the grave is still there");
        assertEquals(3, count(loaded.items(), Material.DIAMOND), "the diamonds that didn't fit survived the reload");
        assertEquals(5, count(loaded.items(), Material.BREAD), "nothing doubled");
        assertEquals(7, loaded.xp());
        assertFalse(loaded.handingOver());
        assertEquals(3, count(this.storedNow(), Material.DIAMOND), "and are stored");
        assertEquals(0, count(this.staff, Material.DIAMOND));
    }

    /** A migration into another storage, then "switch now": the storage used afterwards has the items that came back during the freeze. */
    @Test
    void aMigrationToAnotherStorageThenSwitchNow() throws Exception {
        this.startDiamondHandOver();
        this.startMigrationToYaml(); // copies the grave without the diamonds
        this.returnEveryHandOver(); // the player left while the copy ran
        assertEquals(3, this.inGrave(Material.DIAMOND));
        this.ticksUntil(() -> this.storage().writable(), "the migration ended");
        this.ticks(SECOND);

        // What the "switch now" button does.
        this.plugin.configFile().set("storage.type", "yaml");
        this.plugin.reload();
        awaitGravesLoaded(this.server, this.storage());

        assertEquals(StorageType.YAML, this.storage().backend().type());
        final Grave loaded = this.service().registry().byId(this.grave.id());
        assertNotNull(loaded);
        assertEquals(3, count(loaded.items(), Material.DIAMOND), "the diamonds are in the storage used now");
        assertEquals(5, count(loaded.items(), Material.BREAD), "nothing doubled");
        assertEquals(3, count(this.storedNow(), Material.DIAMOND));
    }

    // ------------------------------------------------------------------ nothing doubled, nothing back

    /** A restore that arrives while a reload reads the graves: the owner gets the items once, and the grave doesn't come back. */
    @Test
    void aGraveRestoredDuringAReloadDoesntComeBack() throws Exception {
        this.restoreFromAfar();
        this.startReconnectingReload();

        awaitGravesLoaded(this.server, this.storage());
        this.ticks(3);

        assertEquals(3, count(this.owner, Material.DIAMOND), "given once");
        assertEquals(5, count(this.owner, Material.BREAD));
        assertNull(this.service().registry().byId(this.grave.id()), "the restored grave doesn't come back");
        assertEquals("restored", this.storedNow().state(), "and is stored as restored");

        this.stop();
        assertEquals("restored", this.storedAfterStop().state(), "also after a restart");
    }

    /** Items that came back during the freeze and were then taken normally are not written back later. */
    @Test
    void itemsTakenAfterTheFreezeAreNotWrittenBack() throws Exception {
        this.startDiamondHandOver();
        assertTrue(this.storage().freeze());
        this.staff.disconnect();
        this.returnEveryHandOver();
        assertEquals(3, this.inGrave(Material.DIAMOND));
        this.storage().unfreeze();
        this.ticks(SECOND);
        assertEquals(3, count(this.storedNow(), Material.DIAMOND));

        this.service().quickLoot(this.owner, this.grave); // the owner empties it normally
        this.ticks(3);
        assertEquals(3, count(this.owner, Material.DIAMOND));
        assertNull(this.service().registry().byId(this.grave.id()));
        this.stop();

        final GraveRecord stored = this.storedAfterStop();
        assertEquals("looted", stored.state(), "stays looted");
        assertEquals(0, count(stored, Material.DIAMOND), "nothing doubled");
        assertFalse(this.actionLog().contains("GRAVE_NOT_SAVED"));
    }
}
