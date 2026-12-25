package de.drhadrian.oGraves.grave;

import de.drhadrian.oGraves.command.Permissions;
import de.drhadrian.oGraves.storage.GraveRecord;
import de.drhadrian.oGraves.support.PluginTestBase;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A grave belongs to the thread of its tombstone's region (Folia), or to the global thread while its
 * chunk isn't loaded. MockBukkit runs every region and the global thread on its one main thread, so
 * "another thread" here is a plain background thread: code that arrives there must leave the grave
 * alone, or hand the work to the grave's thread, where it runs on a later tick. Items for a player
 * leave the grave first and come back if they can't arrive.
 */
class GraveThreadsTest extends PluginTestBase {

    private PlayerMock owner;
    private PlayerMock staff;
    private Grave grave;

    @BeforeEach
    void setUpGrave() {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                this.world.loadChunk(x, z); // so the grave has a region (MockBukkit: the main thread)
            }
        }
        this.owner = this.server.addPlayer("Owner");
        this.owner.addAttachment(this.plugin, Permissions.LOOT, true);
        this.owner.addAttachment(this.plugin, Permissions.TRUST, true);
        this.owner.teleport(new Location(this.world, 0.5, 5, 0.5));
        this.staff = this.server.addPlayer("Staff");
        this.staff.addAttachment(this.plugin, Permissions.OPEN, true);
        this.staff.addAttachment(this.plugin, Permissions.RESTORE, true);
        this.staff.addAttachment(this.plugin, Permissions.REMOVE, true);
        this.server.getPluginManager().callEvent(this.death(this.owner));
        this.grave = this.service().registry().all().iterator().next();
        assertTrue(this.grave.base().ownedHere(), "the main thread owns the grave's region");
        this.messages(this.owner);
        this.messages(this.staff);
    }

    private PlayerDeathEvent death(final PlayerMock player) {
        return new PlayerDeathEvent(player, DamageSource.builder(DamageType.GENERIC).build(),
            new ArrayList<>(List.of(new ItemStack(Material.DIAMOND, 3), new ItemStack(Material.BREAD, 5))), 7, Component.text("died"), true);
    }

    /** Runs {@code task} on a thread that owns no region (and isn't the global thread) and waits for it. */
    private static <T> T elsewhere(final Supplier<T> task) throws Exception {
        return CompletableFuture.supplyAsync(task).get(10, TimeUnit.SECONDS);
    }

    private static void elsewhere(final Runnable task) throws Exception {
        CompletableFuture.runAsync(task).get(10, TimeUnit.SECONDS);
    }

    /** Runs ticks until {@code done} (at most 20). */
    private void ticksUntil(final BooleanSupplier done) {
        for (int i = 0; i < 20 && !done.getAsBoolean(); i++) {
            this.server.getScheduler().performOneTick();
        }
    }

    private void ticks(final int count) {
        for (int i = 0; i < count; i++) {
            this.server.getScheduler().performOneTick();
        }
    }

    private int count(final PlayerMock player, final Material type) {
        int total = 0;
        for (final ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && stack.getType() == type) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    private int inGrave(final Material type) {
        return this.grave.items().stream().filter(i -> i.item().getType() == type).mapToInt(i -> i.item().getAmount()).sum();
    }

    private List<String> messages(final PlayerMock player) {
        final List<String> out = new ArrayList<>();
        Component next;
        while ((next = player.nextComponentMessage()) != null) {
            out.add(PlainTextComponentSerializer.plainText().serialize(GlobalTranslator.render(next, Locale.ENGLISH)));
        }
        return out;
    }

    private GraveRecord stored() {
        this.service().storage().backend().flush().join();
        return this.service().storage().graves().find(this.grave.id()).join();
    }

    // ------------------------------------------------------------------ the grave's own thread

    @Test
    void aLootOnAThreadThatDoesntOwnTheGraveIsRefused() throws Exception {
        elsewhere(() -> this.service().quickLoot(this.owner, this.grave));

        assertEquals(0, this.count(this.owner, Material.DIAMOND), "nothing given");
        assertEquals(3, this.inGrave(Material.DIAMOND), "nothing taken");
        assertTrue(this.messages(this.owner).contains("Graves » You're too far away from the grave."), "refused with a message, never silently");
    }

    @Test
    void trustFromAnotherThreadIsAppliedOnTheGravesNextTick() throws Exception {
        final PlayerMock friend = this.server.addPlayer("Friend");
        assertTrue(elsewhere(() -> this.service().trust(this.owner, this.grave, friend.getUniqueId(), friend.getName())));
        assertFalse(this.grave.isTrusted(friend.getUniqueId()), "not changed on the wrong thread");
        this.ticksUntil(() -> this.grave.isTrusted(friend.getUniqueId()));
        assertTrue(this.grave.isTrusted(friend.getUniqueId()));
    }

    @Test
    void theTickHandsEveryGraveToItsThread() throws Exception {
        this.grave.expiresAt(System.currentTimeMillis() - 1);
        elsewhere(() -> this.service().tick());
        assertTrue(this.grave.isActive(), "not expired on the wrong thread");
        this.ticksUntil(() -> !this.grave.isActive());
        assertEquals(GraveState.EXPIRED, this.grave.state());
    }

    @Test
    void aGraveInAnUnloadedChunkBelongsToTheGlobalThread() throws Exception {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                this.world.unloadChunk(x, z);
            }
        }
        assertFalse(this.grave.base().isLoaded());
        assertTrue(this.service().onGravesThread(this.grave), "the global thread (MockBukkit: the main thread)");
        assertFalse(elsewhere(() -> this.service().onGravesThread(this.grave)));
        final long before = this.grave.expiresAt();
        assertTrue(elsewhere(() -> this.service().extend(this.server.getConsoleSender(), this.grave, 10)));
        assertEquals(before, this.grave.expiresAt(), "not changed on the wrong thread");
        this.ticksUntil(() -> this.grave.expiresAt() != before);
        assertTrue(this.grave.expiresAt() >= before + 10 * 60_000L, "extended on the global thread");
    }

    @Test
    void aDeathWhereThisThreadOwnsNoBlockGetsNoGraveAndKeepsItsDrops() throws Exception {
        final PlayerMock other = this.server.addPlayer("Other");
        other.addAttachment(this.plugin, Permissions.LOOT, true);
        other.teleport(new Location(this.world, 8.5, 5, 8.5));
        final PlayerDeathEvent event = this.death(other);
        assertNull(elsewhere(() -> this.service().handleDeath(event)), "no room this thread may use");
        assertEquals(2, event.getDrops().size(), "the items drop as usual");
        assertEquals(1, this.service().registry().all().size());
    }

    // ------------------------------------------------------------------ restores

    @Test
    void aRestoreFromAnotherThreadIsDoneOnTheGravesThread() throws Exception {
        assertTrue(elsewhere(() -> this.service().restore(this.server.getConsoleSender(), this.grave, this.owner)));
        assertEquals(0, this.count(this.owner, Material.DIAMOND), "the inventory isn't touched from another thread");
        this.ticksUntil(() -> this.count(this.owner, Material.DIAMOND) == 3);
        assertEquals(3, this.count(this.owner, Material.DIAMOND));
        assertEquals(5, this.count(this.owner, Material.BREAD));
        assertNull(this.service().registry().byId(this.grave.id()), "the grave is finished");
        assertEquals("restored", this.stored().state());
    }

    @Test
    void aRestoreToAPlayerWhoLeftKeepsTheItemsInTheGrave() {
        this.owner.disconnect();
        assertTrue(this.service().restore(this.staff, this.grave, this.owner));
        this.ticks(2);

        assertSame(this.grave, this.service().registry().byId(this.grave.id()), "the grave stays");
        assertTrue(this.grave.isActive());
        assertFalse(this.grave.handingOver());
        assertEquals(3, this.inGrave(Material.DIAMOND), "the items came back");
        assertEquals(7, this.grave.xp());
        assertEquals("active", this.stored().state());
        assertTrue(this.messages(this.staff).contains("Graves » Owner left before the items arrived. They stay in the grave."));
    }

    // ------------------------------------------------------------------ a staff menu from afar

    @Test
    void aTakeFromAMenuInAnotherRegionArrivesInTwoSteps() throws Exception {
        final ItemStack shown = this.grave.items().getFirst().item().clone();
        final Material type = shown.getType();
        final int amount = shown.getAmount();
        elsewhere(() -> this.service().takeFromMenu(this.staff, this.grave.id(), 0, shown));
        assertEquals(0, this.count(this.staff, type), "nothing yet");
        this.ticksUntil(() -> this.count(this.staff, type) == amount);

        assertEquals(amount, this.count(this.staff, type));
        assertEquals(0, this.inGrave(type), "out of the grave");
        assertFalse(this.grave.handingOver());
        assertTrue(this.grave.isActive(), "the rest is still there");
    }

    @Test
    void aTakeForAViewerWhoLeftPutsTheStackBack() throws Exception {
        final ItemStack shown = this.grave.items().getFirst().item().clone();
        final Material type = shown.getType();
        final int amount = shown.getAmount();
        elsewhere(() -> this.service().takeFromMenu(this.staff, this.grave.id(), 0, shown));
        this.staff.disconnect();
        this.ticks(3);

        assertEquals(amount, this.inGrave(type), "back in the grave");
        assertEquals(type, this.grave.items().getFirst().item().getType(), "at the same place");
        assertFalse(this.grave.handingOver());
        assertEquals(7, this.grave.xp(), "the experience too");
    }

    // ------------------------------------------------------------------ hand-overs that haven't arrived

    /** Starts a hand-over of everything like one to a player in another region (it can't wait for one in MockBukkit). */
    private void startHandOverOfEverything() throws ReflectiveOperationException {
        final Method start = GraveService.class.getDeclaredMethod("startHandOver", Grave.class, List.class, List.class, int.class);
        start.setAccessible(true);
        start.invoke(this.service(), this.grave, List.of(), this.grave.items(), this.grave.xp());
    }

    @Test
    void whileItemsAreOnTheirWayTheGraveCantExpireOrBeRemoved() throws ReflectiveOperationException {
        this.startHandOverOfEverything();
        assertTrue(this.grave.handingOver());
        assertTrue(this.grave.items().isEmpty(), "out of the grave");
        assertEquals(0, this.stored().xp(), "saved without them");

        this.grave.expiresAt(System.currentTimeMillis() - 1);
        this.service().tick();
        assertTrue(this.grave.isActive(), "expires once they arrived or came back");

        assertFalse(this.service().remove(this.staff, this.grave));
        assertTrue(this.messages(this.staff).contains("Graves » Items from this grave are being handed out right now. Please try again in a moment."));
        assertNotNull(this.service().registry().byId(this.grave.id()));
    }

    @Test
    void onDisableItemsOnTheirWayGoBackIntoTheirGraveAndAreSaved() throws ReflectiveOperationException {
        this.startHandOverOfEverything();
        assertEquals(0, this.stored().xp(), "saved without them");

        this.service().returnHandOvers();

        assertFalse(this.grave.handingOver());
        assertEquals(3, this.inGrave(Material.DIAMOND));
        assertEquals(7, this.grave.xp());
        assertEquals(7, this.stored().xp(), "saved with them again");
    }
}
