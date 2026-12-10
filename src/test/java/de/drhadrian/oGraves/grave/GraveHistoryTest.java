package de.drhadrian.oGraves.grave;

import de.drhadrian.oGraves.command.Permissions;
import de.drhadrian.oGraves.storage.GraveRecord;
import de.drhadrian.oGraves.storage.LootRecord;
import de.drhadrian.oGraves.storage.TestStorage;
import de.drhadrian.oGraves.support.PluginTestBase;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Finished graves (looted, restored, removed) stay in the storage with what they held at death, so
 * staff can see and restore them later, as long as {@code logging.history} is on and
 * {@code logging.keep-days} hasn't removed them. Open and expired graves are never history.
 */
class GraveHistoryTest extends PluginTestBase {

    private PlayerMock owner;
    private PlayerMock staff;

    @BeforeEach
    void setUp() {
        this.world.loadChunk(0, 0);
        this.owner = this.server.addPlayer("Owner");
        this.owner.addAttachment(this.plugin, Permissions.LOOT, true);
        this.owner.teleport(new Location(this.world, 0.5, 5, 0.5));
        this.staff = this.server.addPlayer("Staff");
        this.staff.addAttachment(this.plugin, Permissions.REMOVE, true);
        this.staff.addAttachment(this.plugin, Permissions.RESTORE, true);
    }

    private Grave die() {
        this.server.getPluginManager().callEvent(new PlayerDeathEvent(this.owner, DamageSource.builder(DamageType.GENERIC).build(),
            new ArrayList<>(List.of(new ItemStack(Material.DIAMOND, 3), new ItemStack(Material.BREAD, 5))), 11, Component.text("died"), true));
        return this.service().registry().all().stream().filter(g -> g.isActive()).reduce((a, b) -> b).orElseThrow();
    }

    private GraveRecord stored(final Grave grave) {
        this.service().storage().backend().flush().join();
        return this.service().storage().graves().find(grave.id()).join();
    }

    private int count(final Material type) {
        int total = 0;
        for (final ItemStack stack : this.owner.getInventory().getContents()) {
            if (stack != null && stack.getType() == type) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    @Test
    void aRemovedGraveKeepsWhatWasDestroyed() {
        final Grave grave = this.die();
        this.service().remove(this.staff, grave);
        final GraveRecord record = this.stored(grave);
        assertEquals("removed", record.state());
        assertEquals("Staff", record.finishedBy());
        assertEquals(this.staff.getUniqueId(), record.finishedById());
        assertEquals(2, GraveItems.decode(record.contents()).size(), "the items it still held");
        assertEquals(2, GraveItems.decode(record.snapshot()).size());
        assertEquals(11, record.snapshotXp());
        assertTrue(record.finishedAt() > 0);
    }

    @Test
    void theConsoleIsRecordedAsOGraves() {
        final Grave grave = this.die();
        this.service().removeAll(this.server.getConsoleSender(), List.of(grave), Permissions.PURGE, "purge");
        final GraveRecord record = this.stored(grave);
        assertEquals("#oGraves", record.finishedBy());
        assertNull(record.finishedById());
    }

    @Test
    void theSnapshotIsWhatItHeldAtDeathEvenAfterPartialLooting() {
        final Grave grave = this.die();
        this.service().takeFromMenu(this.owner, grave.id(), 0, grave.items().getFirst().item().clone());
        this.service().takeFromMenu(this.owner, grave.id(), 0, grave.items().getFirst().item().clone());
        final GraveRecord record = this.stored(grave);
        assertEquals("looted", record.state(), "emptied through the menu");
        assertEquals(0, GraveItems.decode(record.contents()).size());
        assertEquals(List.of(Material.DIAMOND, Material.BREAD),
            GraveItems.decode(record.snapshot()).stream().map(i -> i.item().getType()).toList());
    }

    @Test
    void withTheHistoryOffFinishedGravesAreDeletedAndNoLootIsKept() {
        this.plugin.getConfig().set("logging.history", false);
        this.plugin.saveConfig();
        this.plugin.reload();
        final Grave grave = this.die();
        this.service().quickLoot(this.owner, grave);
        assertTrue(this.service().registry().isEmpty(), "looted as usual");
        assertNull(this.stored(grave));
        assertEquals(0L, this.service().storage().loots().count().join());
    }

    @Test
    void restoringAFinishedGraveGivesItsSnapshotAgain() {
        final Grave grave = this.die();
        this.service().quickLoot(this.owner, grave);
        this.owner.getInventory().clear();
        final int xpBefore = this.owner.getTotalExperience();
        final GraveRecord looted = this.stored(grave);

        assertTrue(this.service().restoreFinished(this.staff, looted, this.owner));
        assertEquals(3, this.count(Material.DIAMOND));
        assertEquals(5, this.count(Material.BREAD));
        assertEquals(xpBefore + 11, this.owner.getTotalExperience());
        final GraveRecord after = this.stored(grave);
        assertEquals("restored", after.state());
        assertEquals("Staff", after.finishedBy());
        final List<LootRecord> log = this.service().storage().loots().ofPlayer(this.owner.getUniqueId(), 1, 10).join();
        assertEquals("restore", log.getFirst().kind(), "logged as a restore");
        assertEquals(8, log.getFirst().itemCount());
        assertTrue(this.service().registry().isEmpty(), "it doesn't come back into the world");
    }

    @Test
    void twoStaffConfirmingTheSameGraveOnlyGiveItOnce() {
        final Grave grave = this.die();
        this.service().quickLoot(this.owner, grave);
        this.owner.getInventory().clear();
        final GraveRecord seenByBoth = this.stored(grave);
        final PlayerMock other = this.server.addPlayer("Other");
        other.addAttachment(this.plugin, Permissions.RESTORE, true);
        assertTrue(this.service().restoreFinished(this.staff, seenByBoth, this.owner));
        assertFalse(this.service().restoreFinished(other, seenByBoth, this.owner), "the second, stale confirmation is refused");
        assertEquals(3, this.count(Material.DIAMOND));
        assertTrue(this.service().restoreFinished(other, this.stored(grave), this.owner), "after looking again it is a deliberate second restore");
        assertEquals(6, this.count(Material.DIAMOND));
    }

    @Test
    void restoringFinishedGravesNeedsThePermissionAndAFinishedGrave() {
        final Grave grave = this.die();
        final GraveRecord live = this.stored(grave);
        assertFalse(this.service().restoreFinished(this.staff, live, this.owner), "an open grave is restored the normal way");
        this.service().quickLoot(this.owner, grave);
        this.owner.getInventory().clear();
        final PlayerMock helper = this.server.addPlayer("Helper");
        assertFalse(this.service().restoreFinished(helper, this.stored(grave), this.owner));
        assertEquals(0, this.count(Material.DIAMOND), "nothing given");
    }

    @Test
    void finishedGravesAreNotLoadedOnStartOrAfterAReload() {
        final Grave looted = this.die();
        this.service().quickLoot(this.owner, looted);
        this.owner.teleport(new Location(this.world, 4.5, 5, 0.5));
        final Grave open = this.die();
        this.plugin.reload();
        this.plugin.reloadStorage(true);
        awaitGravesLoaded(this.server, this.service().storage());
        assertEquals(List.of(open.id()), this.service().registry().all().stream().map(Grave::id).toList());
        assertNotNull(this.stored(looted), "still in the storage");
    }

    @Test
    void keepDaysDeletesOldHistoryButNeverOpenOrExpiredGraves() {
        final Grave open = this.die();
        final long day = 24L * 60 * 60 * 1000;
        final long now = System.currentTimeMillis();
        final UUID someone = UUID.randomUUID();
        final GraveRecord old = TestStorage.lootedGrave(someone, now - 40 * day);
        final GraveRecord recent = TestStorage.lootedGrave(someone, now - day);
        this.service().storage().graves().save(old).join();
        this.service().storage().graves().save(recent).join();
        this.service().storage().loots().add(TestStorage.loot(someone, someone, now - 40 * day)).join();
        this.service().storage().loots().add(TestStorage.loot(someone, someone, now - day)).join();

        this.plugin.getConfig().set("logging.keep-days", 30);
        this.plugin.saveConfig();
        this.plugin.reload(); // a new keep-days takes effect right away
        this.service().storage().backend().flush().join();

        assertNull(this.service().storage().graves().find(old.id()).join());
        assertNotNull(this.service().storage().graves().find(recent.id()).join());
        assertNotNull(this.stored(open), "an open grave is data, not history");
        assertEquals(1L, this.service().storage().loots().count().join());
    }
}
