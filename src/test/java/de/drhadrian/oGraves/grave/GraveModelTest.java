package de.drhadrian.oGraves.grave;

import de.drhadrian.oGraves.storage.GraveRecord;
import de.drhadrian.oGraves.support.PluginTestBase;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The grave model: item encoding, trusted players, storage records, head rotation. */
class GraveModelTest extends PluginTestBase {

    @Test
    void itemsSurviveEncodingWithSlotsAndEnchantments() {
        final ItemStack sword = new ItemStack(Material.DIAMOND_SWORD);
        sword.addUnsafeEnchantment(Enchantment.SHARPNESS, 5);
        final List<GraveItem> items = List.of(new GraveItem(0, sword), new GraveItem(39, new ItemStack(Material.DIAMOND_HELMET)),
            new GraveItem(GraveItem.NO_SLOT, new ItemStack(Material.OAK_LOG, 64)));
        final List<GraveItem> decoded = GraveItems.decode(GraveItems.encode(items));
        assertEquals(3, decoded.size());
        for (int i = 0; i < items.size(); i++) {
            assertEquals(items.get(i).slot(), decoded.get(i).slot());
            assertEquals(items.get(i).item(), decoded.get(i).item());
        }
        assertEquals(66, GraveItems.count(decoded));
    }

    @Test
    void emptyListEncodes() {
        assertEquals(List.of(), GraveItems.decode(GraveItems.encode(List.of())));
    }

    @Test
    void corruptItemDataIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> GraveItems.decode(new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> GraveItems.decode(new byte[]{9, 0, 0, 0, 0}), "unknown version");
        assertThrows(IllegalArgumentException.class, () -> GraveItems.decode(new byte[]{1, 0, 0, 0, 2}), "count without items");
        assertThrows(IllegalArgumentException.class, () -> GraveItems.decode(new byte[]{1, -1, -1, -1, -1}), "negative count");
        final byte[] valid = GraveItems.encode(List.of(new GraveItem(1, new ItemStack(Material.STONE))));
        final byte[] longer = java.util.Arrays.copyOf(valid, valid.length + 1);
        assertThrows(IllegalArgumentException.class, () -> GraveItems.decode(longer), "trailing bytes");
    }

    @Test
    void slotsOutsideThePlayerInventoryBecomeNoSlot() {
        assertEquals(GraveItem.NO_SLOT, new GraveItem(41, new ItemStack(Material.STONE)).slot());
        assertEquals(GraveItem.NO_SLOT, new GraveItem(-7, new ItemStack(Material.STONE)).slot());
        assertEquals(40, new GraveItem(40, new ItemStack(Material.STONE)).slot());
    }

    @Test
    void trustedPlayersRoundTripAndSkipGarbage() {
        final Map<UUID, String> trusted = new LinkedHashMap<>();
        trusted.put(UUID.randomUUID(), "Alex");
        trusted.put(UUID.randomUUID(), "Bob_2");
        assertEquals(trusted, Grave.decodeTrusted(Grave.encodeTrusted(trusted)));
        assertEquals(Map.of(), Grave.decodeTrusted(""));
        assertEquals(Map.of(), Grave.decodeTrusted(null));
        final UUID id = UUID.randomUUID();
        assertEquals(Map.of(id, "Ok"), Grave.decodeTrusted("nonsense;=x;not-a-uuid=Bob;" + id + "=Ok"));
    }

    @Test
    void recordKeepsEveryField() {
        final Grave grave = new Grave(UUID.randomUUID(), UUID.randomUUID(), "Steve", new BlockPos(UUID.randomUUID(), 1, 2, 3), "world",
            TombstoneStyle.SLAB, "minecraft:stone_brick_slab[type=top,waterlogged=false]", "minecraft:air", "minecraft:water[level=0]",
            100L, 200L);
        grave.items(List.of(new GraveItem(5, new ItemStack(Material.BREAD, 3))));
        grave.xp(42);
        grave.placed(true);
        grave.warned(true);
        grave.trust(UUID.randomUUID(), "Alex");
        final GraveRecord record = grave.record();
        assertEquals("slab", record.style());
        assertEquals("active", record.state());
        assertEquals(42, record.xp());
        assertTrue(record.placed());
        assertTrue(record.warned());
        assertEquals(1, Grave.decodeTrusted(record.trusted()).size());
        assertEquals(1, GraveItems.decode(record.contents()).size());
        assertEquals(new BlockPos(record.world(), 1, 3, 3), grave.head());
    }

    @Test
    void unreadableContentsAreKeptUnchanged() {
        final Grave grave = new Grave(UUID.randomUUID(), UUID.randomUUID(), "Steve", new BlockPos(UUID.randomUUID(), 1, 2, 3), "world",
            TombstoneStyle.WALL, "minecraft:stone_brick_wall", "minecraft:air", "minecraft:air", 1L, 2L);
        final byte[] raw = {7, 7, 7};
        grave.unreadableContents(raw);
        assertTrue(grave.unreadable());
        assertFalse(grave.isEmpty(), "an unreadable grave is never deleted as empty");
        assertEquals(raw, grave.record().contents());
    }

    @Test
    void trustRules() {
        final UUID owner = UUID.randomUUID();
        final UUID friend = UUID.randomUUID();
        final Grave grave = new Grave(UUID.randomUUID(), owner, "Steve", new BlockPos(UUID.randomUUID(), 0, 0, 0), "world",
            TombstoneStyle.WALL, "minecraft:stone_brick_wall", "minecraft:air", "minecraft:air", 1L, 2L);
        assertTrue(grave.mayLoot(owner));
        assertFalse(grave.mayLoot(friend));
        assertTrue(grave.trust(friend, "Alex"));
        assertFalse(grave.trust(friend, "Alex"), "already trusted");
        assertTrue(grave.mayLoot(friend));
        assertTrue(grave.untrust(friend));
        assertFalse(grave.untrust(friend));
        assertFalse(grave.mayLoot(friend));
    }

    @Test
    void headFacesWhereThePlayerLooked() {
        assertEquals(BlockFace.SOUTH, GraveService.rotation(0f));
        assertEquals(BlockFace.WEST, GraveService.rotation(90f));
        assertEquals(BlockFace.NORTH, GraveService.rotation(180f));
        assertEquals(BlockFace.NORTH, GraveService.rotation(-180f));
        assertEquals(BlockFace.EAST, GraveService.rotation(-90f));
        assertEquals(BlockFace.SOUTH, GraveService.rotation(359f));
        assertEquals(BlockFace.SOUTH_SOUTH_WEST, GraveService.rotation(22.5f));
    }

    @Test
    void theHeadstoneTurnsWithTheHead() {
        for (int step = 0; step < 16; step++) {
            final float yaw = step * 22.5f;
            assertEquals(yaw, GraveService.yaw(GraveService.rotation(yaw)), "step " + step);
        }
        assertEquals(90f, GraveService.yaw(BlockFace.WEST));
        assertEquals(0f, GraveService.yaw(BlockFace.UP), "not a head rotation");
    }
}
