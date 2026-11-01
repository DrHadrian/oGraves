package de.drhadrian.oGraves.grave;

import de.drhadrian.oGraves.command.Permissions;
import de.drhadrian.oGraves.storage.GraveRecord;
import de.drhadrian.oGraves.storage.LootRecord;
import de.drhadrian.oGraves.storage.StorageManager;
import de.drhadrian.oGraves.support.PluginTestBase;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A grave's whole life on a simulated server: dying, looting, sharing, expiring, staff actions, protection. */
class GraveLifecycleTest extends PluginTestBase {

    private PlayerMock owner;

    @BeforeEach
    void setUpOwner() {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                this.world.loadChunk(x, z); // MockBukkit only reports chunks as loaded after an explicit load
            }
        }
        this.owner = this.server.addPlayer("Owner");
        this.owner.addAttachment(this.plugin, Permissions.LOOT, true);
        this.owner.teleport(new Location(this.world, 0.5, 5, 0.5));
    }

    // ------------------------------------------------------------------ helpers

    /** Fires a death like the server does: everything in the inventory drops, plus {@code xp}. */
    private PlayerDeathEvent die(final PlayerMock player, final int xp) {
        final List<ItemStack> drops = new ArrayList<>();
        for (final ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && !stack.isEmpty()) {
                drops.add(stack.clone());
            }
        }
        return this.die(player, drops, xp, DamageType.GENERIC, false);
    }

    private PlayerDeathEvent die(final PlayerMock player, final List<ItemStack> drops, final int xp, final DamageType cause,
                                 final boolean keepInventory) {
        final PlayerDeathEvent event = new PlayerDeathEvent(player, DamageSource.builder(cause).build(), drops, xp,
            Component.text(player.getName() + " died"), true);
        event.setKeepInventory(keepInventory);
        this.server.getPluginManager().callEvent(event);
        if (!keepInventory && event.getDrops().isEmpty()) {
            player.getInventory().clear(); // what the server does after the event
        }
        return event;
    }

    private Grave onlyGrave() {
        final List<Grave> all = List.copyOf(this.service().registry().all());
        assertEquals(1, all.size(), "graves");
        return all.getFirst();
    }

    private void fillOwner() {
        this.owner.getInventory().setItem(0, new ItemStack(Material.DIAMOND_SWORD));
        this.owner.getInventory().setItem(10, new ItemStack(Material.COBBLESTONE, 64));
        this.owner.getInventory().setItem(39, new ItemStack(Material.DIAMOND_HELMET));
        this.owner.getInventory().setItem(40, new ItemStack(Material.SHIELD));
    }

    /** Every chat message the player got since the last call, as English plain text. */
    private static List<String> messages(final PlayerMock player) {
        final List<String> out = new ArrayList<>();
        Component next;
        while ((next = player.nextComponentMessage()) != null) {
            out.add(PlainTextComponentSerializer.plainText().serialize(GlobalTranslator.render(next, Locale.ENGLISH)));
        }
        return out;
    }

    private static boolean anyContains(final List<String> messages, final String text) {
        return messages.stream().anyMatch(m -> m.contains(text));
    }

    private Block block(final int x, final int y, final int z) {
        return this.world.getBlockAt(x, y, z);
    }

    private void flush() {
        this.service().storage().backend().flush().join();
    }

    // ------------------------------------------------------------------ dying

    @Test
    void deathCreatesAGraveWithTheItemsAndXpAndATombstone() {
        this.fillOwner();
        final PlayerDeathEvent event = this.die(this.owner, 25);

        assertTrue(event.getDrops().isEmpty(), "nothing drops");
        assertEquals(0, event.getDroppedExp(), "no xp orbs");
        final Grave grave = this.onlyGrave();
        assertEquals(this.owner.getUniqueId(), grave.owner());
        assertEquals(25, grave.xp());
        assertEquals(4, grave.items().size());
        assertTrue(grave.items().stream().anyMatch(i -> i.slot() == 39 && i.item().getType() == Material.DIAMOND_HELMET));
        assertTrue(grave.items().stream().anyMatch(i -> i.slot() == 40 && i.item().getType() == Material.SHIELD));
        assertEquals(new BlockPos(this.world.getUID(), 0, 5, 0), grave.base());
        assertEquals(Material.BARRIER, this.block(0, 5, 0).getType());
        assertEquals(Material.PLAYER_HEAD, this.block(0, 6, 0).getType());
        assertTrue(this.service().isMarked(this.block(0, 6, 0)), "the head carries the hidden grave tag");
        assertTrue(this.service().isMarked(this.block(0, 5, 0)), "the base is found through the head above it");
        assertTrue(this.plugin.shownTexts.contains(grave.id()), "floating text shown");
        assertTrue(grave.expiresAt() - System.currentTimeMillis() > 179 * 60_000L, "lasts 3 hours");

        this.flush();
        assertEquals(1, this.service().storage().graves().findAll().join().size(), "saved");
        this.server.getScheduler().performOneTick();
        assertTrue(anyContains(messages(this.owner), "Your items are in a grave at 0, 5, 0"));
    }

    @Test
    void noGraveWithKeepInventoryNothingToDropOnlyXpTheVoidOrWithoutPermission() {
        final List<ItemStack> drops = new ArrayList<>(List.of(new ItemStack(Material.STONE)));
        assertEquals(1, this.die(this.owner, drops, 5, DamageType.GENERIC, true).getDrops().size(), "keepInventory");
        assertEquals(5, this.die(this.owner, new ArrayList<>(), 5, DamageType.GENERIC, false).getDroppedExp(), "only xp drops as orbs");
        final List<ItemStack> voidDrops = new ArrayList<>(List.of(new ItemStack(Material.STONE)));
        assertEquals(1, this.die(this.owner, voidDrops, 0, DamageType.OUT_OF_WORLD, false).getDrops().size(), "void");
        final PlayerMock noPermission = this.server.addPlayer("Guest");
        final List<ItemStack> guestDrops = new ArrayList<>(List.of(new ItemStack(Material.STONE)));
        assertEquals(1, this.die(noPermission, guestDrops, 0, DamageType.GENERIC, false).getDrops().size(), "no permission");
        assertTrue(this.service().registry().isEmpty());
        assertEquals(Material.AIR, this.block(0, 5, 0).getType());
    }

    @Test
    void lockedStorageMeansVanillaDrops() {
        field(this.plugin, "storage", StorageManager.class).lock("test");
        this.fillOwner();
        final PlayerDeathEvent event = this.die(this.owner, 3);
        assertEquals(4, event.getDrops().size());
        assertEquals(3, event.getDroppedExp());
        assertTrue(this.service().registry().isEmpty());
        this.server.getScheduler().performOneTick();
        assertTrue(anyContains(messages(this.owner), "Graves are unavailable right now"));
    }

    @Test
    void containersAndOtherGravesAreNeverReplaced() {
        this.block(0, 5, 0).setType(Material.CHEST);
        this.fillOwner();
        this.die(this.owner, 0);
        final Grave first = this.onlyGrave();
        assertEquals(Material.CHEST, this.block(0, 5, 0).getType(), "the chest stays");
        assertNotEquals(new BlockPos(this.world.getUID(), 0, 5, 0), first.base());

        this.owner.getInventory().setItem(0, new ItemStack(Material.STONE));
        this.owner.teleport(first.base().center());
        this.die(this.owner, 0);
        assertEquals(2, this.service().registry().all().size());
        final Grave second = this.service().registry().all().stream().filter(g -> g != first).findFirst().orElseThrow();
        assertNotEquals(first.base(), second.base(), "a second death at the same spot gets its own place");
        assertNotEquals(first.head(), second.base());
    }

    @Test
    void solidBlocksAreReplacedAndPutBackAfterwards() {
        this.block(0, 5, 0).setType(Material.STONE);
        this.block(0, 6, 0).setType(Material.OAK_PLANKS);
        this.owner.getInventory().setItem(0, new ItemStack(Material.BREAD));
        this.die(this.owner, 0);
        final Grave grave = this.onlyGrave();
        assertEquals(new BlockPos(this.world.getUID(), 0, 5, 0), grave.base(), "died inside blocks: exactly there");
        this.service().quickLoot(this.owner, grave);
        assertEquals(Material.STONE, this.block(0, 5, 0).getType());
        assertEquals(Material.OAK_PLANKS, this.block(0, 6, 0).getType());
    }

    // ------------------------------------------------------------------ looting

    @Test
    void ownerGetsEverythingBackIntoTheSameSlotsAndTheGraveDisappears() {
        this.fillOwner();
        this.die(this.owner, 25);
        final Grave grave = this.onlyGrave();
        final int xpBefore = this.owner.getTotalExperience();
        messages(this.owner);

        this.service().quickLoot(this.owner, grave);

        assertEquals(Material.DIAMOND_SWORD, this.owner.getInventory().getItem(0).getType());
        assertEquals(64, this.owner.getInventory().getItem(10).getAmount());
        assertEquals(Material.DIAMOND_HELMET, Objects.requireNonNull(this.owner.getInventory().getHelmet()).getType(), "armor is worn again");
        assertEquals(Material.SHIELD, this.owner.getInventory().getItemInOffHand().getType());
        assertEquals(xpBefore + 25, this.owner.getTotalExperience());
        assertTrue(this.service().registry().isEmpty(), "emptied graves go away");
        assertEquals(Material.AIR, this.block(0, 5, 0).getType(), "original blocks back");
        assertEquals(Material.AIR, this.block(0, 6, 0).getType());
        assertFalse(this.plugin.shownTexts.contains(grave.id()));
        assertTrue(anyContains(messages(this.owner), "You got your items back"));

        this.flush();
        assertTrue(this.service().storage().graves().findLive().join().isEmpty(), "not loaded again");
        final GraveRecord kept = this.service().storage().graves().find(grave.id()).join();
        assertEquals("looted", kept.state(), "kept as history");
        assertEquals("Owner", kept.finishedBy());
        assertEquals(this.owner.getUniqueId(), kept.finishedById());
        assertEquals(4, GraveItems.decode(kept.snapshot()).size(), "with what it held at death");
        assertEquals(25, kept.snapshotXp());
        final List<LootRecord> log = this.service().storage().loots().ofPlayer(this.owner.getUniqueId(), 1, 10).join();
        assertEquals(1, log.size());
        assertEquals("owner", log.getFirst().kind());
        assertEquals(1 + 64 + 1 + 1, log.getFirst().itemCount());
        assertEquals(25, log.getFirst().xp());
    }

    @Test
    void aFullInventoryLeavesTheRestInTheGrave() {
        this.fillOwner();
        this.die(this.owner, 0);
        final Grave grave = this.onlyGrave();
        for (int i = 0; i < 36; i++) {
            this.owner.getInventory().setItem(i, new ItemStack(Material.DIRT, 64));
        }
        messages(this.owner);
        this.service().quickLoot(this.owner, grave);
        assertTrue(anyContains(messages(this.owner), "Your inventory is full, so 65 items stay in the grave"));
        assertEquals(2, grave.items().size(), "sword and cobblestone stay; helmet and shield went to their free slots");
        assertNotNull(this.service().registry().byId(grave.id()));
        assertEquals(Material.PLAYER_HEAD, this.block(0, 6, 0).getType());
    }

    @Test
    void strangersCantLootTrustedPlayersCanAndTheOwnerIsTold() {
        this.fillOwner();
        this.die(this.owner, 10);
        final Grave grave = this.onlyGrave();
        final PlayerMock friend = this.server.addPlayer("Friend");
        friend.addAttachment(this.plugin, Permissions.LOOT, true);
        friend.addAttachment(this.plugin, Permissions.TRUST, true);
        this.owner.addAttachment(this.plugin, Permissions.TRUST, true);

        this.service().quickLoot(friend, grave);
        assertTrue(anyContains(messages(friend), "This is Owner's grave"));
        assertEquals(4, grave.items().size(), "untouched");

        messages(this.owner);
        assertTrue(this.service().trust(this.owner, grave, friend.getUniqueId(), friend.getName()));
        assertTrue(anyContains(messages(friend), "Owner shared their grave"));
        this.service().quickLoot(friend, grave);

        assertNull(friend.getInventory().getHelmet(), "armor is not put on for others");
        assertEquals(10, friend.getTotalExperience());
        assertTrue(this.service().registry().isEmpty());
        assertTrue(anyContains(messages(this.owner), "Friend took 67 items from your grave"));
    }

    @Test
    void untrustingTakesTheRightAway() {
        this.fillOwner();
        this.die(this.owner, 0);
        final Grave grave = this.onlyGrave();
        final PlayerMock friend = this.server.addPlayer("Friend");
        friend.addAttachment(this.plugin, Permissions.LOOT, true);
        this.owner.addAttachment(this.plugin, Permissions.TRUST, true);
        this.service().trust(this.owner, grave, friend.getUniqueId(), friend.getName());
        assertTrue(this.service().untrust(this.owner, grave, friend.getUniqueId(), friend.getName()));
        this.service().quickLoot(friend, grave);
        assertEquals(4, grave.items().size());
        assertFalse(this.service().trust(this.owner, grave, this.owner.getUniqueId(), "Owner"), "not yourself");
    }

    @Test
    void trustNeedsThePermissionAndOwnership() {
        this.fillOwner();
        this.die(this.owner, 0);
        final Grave grave = this.onlyGrave();
        final PlayerMock other = this.server.addPlayer("Other");
        assertFalse(this.service().trust(this.owner, grave, other.getUniqueId(), "Other"), "owner lacks ograves.command.trust");
        other.addAttachment(this.plugin, Permissions.TRUST, true);
        assertFalse(this.service().trust(other, grave, other.getUniqueId(), "Other"), "not their grave");
        assertTrue(grave.trusted().isEmpty());
    }

    @Test
    void theMenuTakesSingleStacksAndRejectsStaleClicks() {
        this.fillOwner();
        this.die(this.owner, 7);
        final Grave grave = this.onlyGrave();
        this.service().openMenu(this.owner, grave);
        assertNotNull(this.service().menus().menuOf(this.owner));
        final ItemStack first = grave.items().getFirst().item().clone();

        this.service().takeFromMenu(this.owner, grave.id(), 0, new ItemStack(Material.BEDROCK));
        assertEquals(4, grave.items().size(), "a stale click takes nothing");

        this.service().takeFromMenu(this.owner, grave.id(), 0, first);
        assertEquals(3, grave.items().size());
        assertEquals(0, grave.xp(), "xp comes with the first item");
        assertTrue(Arrays.stream(this.owner.getInventory().getStorageContents()).anyMatch(s -> s != null && s.isSimilar(first)));
    }

    @Test
    void graveBlocksCantBeBroken() {
        this.fillOwner();
        this.die(this.owner, 0);
        final PlayerMock breaker = this.server.addPlayer("Breaker");
        final BlockBreakEvent event = new BlockBreakEvent(this.block(0, 6, 0), breaker);
        this.server.getPluginManager().callEvent(event);
        assertTrue(event.isCancelled());
        assertEquals(Material.PLAYER_HEAD, this.block(0, 6, 0).getType());
        final BlockBreakEvent base = new BlockBreakEvent(this.block(0, 5, 0), this.owner);
        this.server.getPluginManager().callEvent(base);
        assertTrue(base.isCancelled());
    }

    // ------------------------------------------------------------------ expiry and staff

    @Test
    void expiredGravesLoseTheTombstoneKeepTheItemsAndTellTheOfflineOwner() {
        this.fillOwner();
        this.die(this.owner, 0);
        final Grave grave = this.onlyGrave();
        this.owner.disconnect();
        grave.expiresAt(System.currentTimeMillis() - 1);

        this.service().tick();

        assertEquals(GraveState.EXPIRED, grave.state());
        assertFalse(grave.placed());
        assertEquals(Material.AIR, this.block(0, 5, 0).getType());
        assertEquals(Material.AIR, this.block(0, 6, 0).getType());
        assertNull(this.service().registry().at(this.block(0, 6, 0)), "no longer protected");
        assertEquals(4, grave.items().size(), "the items are kept for the staff");
        this.flush();
        assertEquals(1, this.service().storage().notifications().count().join(), "notification waits for the owner");
        assertEquals("expired", this.service().storage().graves().findAll().join().getFirst().state());
        assertEquals(0L, this.service().storage().graves().findAll().join().getFirst().finishedAt(), "expired is not finished");
    }

    @Test
    void ownersAreWarnedOnceShortlyBeforeExpiry() {
        this.fillOwner();
        this.die(this.owner, 0);
        final Grave grave = this.onlyGrave();
        grave.expiresAt(System.currentTimeMillis() + 5 * 60_000L);
        messages(this.owner);
        this.service().tick();
        assertTrue(grave.warned());
        assertTrue(anyContains(messages(this.owner), "expires in"));
        this.service().tick();
        assertFalse(anyContains(messages(this.owner), "expires in"), "only once");
    }

    @Test
    void staffRestoreGivesEverythingBackAndRemovesTheGrave() {
        this.fillOwner();
        this.die(this.owner, 12);
        final Grave grave = this.onlyGrave();
        grave.expiresAt(System.currentTimeMillis() - 1);
        this.service().tick();
        assertTrue(this.service().restore(this.server.getConsoleSender(), grave, this.owner));
        assertEquals(Material.DIAMOND_HELMET, Objects.requireNonNull(this.owner.getInventory().getHelmet()).getType());
        assertTrue(this.service().registry().isEmpty());
        this.flush();
        assertEquals("restore", this.service().storage().loots().ofPlayer(this.owner.getUniqueId(), 1, 10).join().getFirst().kind());
    }

    @Test
    void extendingAndRemovingNeedTheirPermissions() {
        this.fillOwner();
        this.die(this.owner, 0);
        final Grave grave = this.onlyGrave();
        final PlayerMock staff = this.server.addPlayer("Staff");
        final long before = grave.expiresAt();
        assertFalse(this.service().extend(staff, grave, 60));
        staff.addAttachment(this.plugin, Permissions.EXTEND, true);
        assertTrue(this.service().extend(staff, grave, 60));
        assertEquals(before + 60 * 60_000L, grave.expiresAt());
        assertFalse(this.service().remove(staff, grave));
        staff.addAttachment(this.plugin, Permissions.REMOVE, true);
        assertTrue(this.service().remove(staff, grave));
        assertTrue(this.service().registry().isEmpty());
        assertEquals(Material.AIR, this.block(0, 6, 0).getType(), "tombstone gone");
    }

    @Test
    void expiredGravesCantBeLootedByTheOwner() {
        this.fillOwner();
        this.die(this.owner, 0);
        final Grave grave = this.onlyGrave();
        grave.expiresAt(System.currentTimeMillis() - 1);
        this.service().tick();
        messages(this.owner);
        this.service().quickLoot(this.owner, grave);
        assertEquals(4, grave.items().size());
        assertTrue(anyContains(messages(this.owner), "has expired"));
    }

    @Test
    void theStyleIsKeptPerGrave() {
        this.fillOwner();
        this.die(this.owner, 0);
        final Grave headstone = this.onlyGrave();
        assertEquals(TombstoneStyle.HEADSTONE, headstone.style());

        this.plugin.getConfig().set("tombstone.style", "wall");
        this.plugin.saveConfig();
        this.plugin.reload();
        assertEquals(Material.BARRIER, this.block(0, 5, 0).getType(), "existing graves keep their style");

        this.owner.teleport(new Location(this.world, 4.5, 5, 0.5));
        this.fillOwner();
        this.die(this.owner, 0);
        final Grave wall = this.service().registry().all().stream().filter(g -> g != headstone).findFirst().orElseThrow();
        assertEquals(TombstoneStyle.WALL, wall.style());
        assertEquals(Material.STONE_BRICK_WALL, wall.base().block().getType());
        assertEquals(Material.PLAYER_HEAD, wall.base().up(1).block().getType());

        this.service().quickLoot(this.owner, headstone);
        assertEquals(Material.AIR, this.block(0, 5, 0).getType(), "the barrier goes with the grave");
        assertEquals(Material.AIR, this.block(0, 6, 0).getType());
    }

    @Test
    void graveSurvivesAReload() {
        this.fillOwner();
        this.die(this.owner, 0);
        final Grave grave = this.onlyGrave();
        this.plugin.reload();
        assertEquals(grave.id(), this.onlyGrave().id());
        assertEquals(Material.PLAYER_HEAD, this.block(0, 6, 0).getType());
        assertNotNull(this.service().registry().at(this.block(0, 5, 0)));
    }

    @Test
    void aRollbackThatPutTheOriginalBlocksBackIsRepaired() {
        this.fillOwner();
        this.die(this.owner, 0);
        final Grave grave = this.onlyGrave();
        this.block(0, 6, 0).setType(Material.AIR);
        this.block(0, 5, 0).setType(Material.AIR);
        this.service().onChunkReady(grave);
        assertEquals(Material.BARRIER, this.block(0, 5, 0).getType());
        assertEquals(Material.PLAYER_HEAD, this.block(0, 6, 0).getType());
        assertTrue(this.service().brokenGraves().isEmpty());

        this.block(0, 6, 0).setType(Material.GLASS);
        this.service().onChunkReady(grave);
        assertEquals(Material.GLASS, this.block(0, 6, 0).getType(), "never overwrites something else");
        assertEquals(List.of(grave.id()), List.copyOf(this.service().brokenGraves()));
    }

    @Test
    void headCarriesTheTagEvenWithoutStorage() {
        this.fillOwner();
        this.die(this.owner, 0);
        final Block head = this.block(0, 6, 0);
        assertTrue(this.service().isMarked(head));
        assertFalse(this.service().isMarked(head.getRelative(BlockFace.UP)));
    }
}
