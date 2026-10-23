package de.drhadrian.oGraves.listener;

import de.drhadrian.oGraves.command.Permissions;
import de.drhadrian.oGraves.grave.Grave;
import de.drhadrian.oGraves.storage.StorageManager;
import de.drhadrian.oGraves.support.PluginTestBase;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tombstones can't be broken, pushed, flooded or burnt; also while the storage is locked. */
class ProtectionTest extends PluginTestBase {

    private Block base;
    private Block head;
    private PlayerMock stranger;

    @BeforeEach
    void setUpGrave() {
        this.world.loadChunk(0, 0);
        final PlayerMock owner = this.server.addPlayer("Owner");
        owner.addAttachment(this.plugin, Permissions.LOOT, true);
        owner.teleport(new Location(this.world, 0.5, 5, 0.5));
        this.server.getPluginManager().callEvent(new PlayerDeathEvent(owner, DamageSource.builder(DamageType.GENERIC).build(),
            new ArrayList<>(List.of(new ItemStack(Material.DIAMOND))), 0, Component.text("died"), true));
        final Grave grave = this.service().registry().all().iterator().next();
        this.base = grave.base().block();
        this.head = this.base.getRelative(BlockFace.UP);
        this.stranger = this.server.addPlayer("Stranger");
    }

    private boolean cancelled(final org.bukkit.event.Cancellable event) {
        this.server.getPluginManager().callEvent((org.bukkit.event.Event) event);
        return event.isCancelled();
    }

    @Test
    void playersCantBreakEitherBlock() {
        assertTrue(this.cancelled(new BlockBreakEvent(this.head, this.stranger)));
        assertTrue(this.cancelled(new BlockBreakEvent(this.base, this.stranger)));
        assertFalse(this.cancelled(new BlockBreakEvent(this.base.getRelative(BlockFace.EAST), this.stranger)), "other blocks are fine");
    }

    @Test
    void pistonsCantPushOrPullTheTombstone() {
        final Block piston = this.base.getRelative(BlockFace.WEST);
        assertTrue(this.cancelled(new BlockPistonExtendEvent(piston, List.of(this.base), BlockFace.EAST)), "pushing the base");
        assertTrue(this.cancelled(new BlockPistonExtendEvent(piston, List.of(), BlockFace.EAST)), "the piston head moving into it");
        final Block pusher = this.base.getRelative(BlockFace.NORTH, 2);
        assertTrue(this.cancelled(new BlockPistonExtendEvent(pusher, List.of(this.base.getRelative(BlockFace.NORTH)), BlockFace.SOUTH)),
            "a block pushed into it");
        assertTrue(this.cancelled(new BlockPistonRetractEvent(piston, List.of(this.base), BlockFace.WEST)), "pulling it");
        final Block far = this.base.getRelative(BlockFace.WEST, 5);
        assertFalse(this.cancelled(new BlockPistonExtendEvent(far, List.of(far.getRelative(BlockFace.UP)), BlockFace.UP)), "other pistons work");
    }

    @Test
    void liquidsAndFireCantTouchIt() {
        assertTrue(this.cancelled(new BlockFromToEvent(this.base.getRelative(BlockFace.EAST), this.base)));
        assertTrue(this.cancelled(new BlockFromToEvent(this.head.getRelative(BlockFace.EAST), BlockFace.WEST)));
        assertFalse(this.cancelled(new BlockFromToEvent(this.base.getRelative(BlockFace.EAST, 2), BlockFace.EAST)));
        assertTrue(this.cancelled(new BlockBurnEvent(this.base, null)));
    }

    @Test
    void stillProtectedWhileTheStorageIsLocked() {
        final StorageManager storage = field(this.plugin, "storage", StorageManager.class);
        storage.lock("test");
        this.service().clearLoaded(); // the graves are unknown while locked
        assertTrue(this.service().registry().isEmpty());
        assertTrue(this.cancelled(new BlockBreakEvent(this.head, this.stranger)), "found by the hidden tag on the head");
        assertTrue(this.cancelled(new BlockBreakEvent(this.base, this.stranger)), "the base is the block under a tagged head");
        assertTrue(this.cancelled(new BlockPistonExtendEvent(this.base.getRelative(BlockFace.WEST), List.of(this.base), BlockFace.EAST)));
    }
}
