package de.drhadrian.oGraves.grave;

import de.drhadrian.oGraves.support.PluginTestBase;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where looted items go. */
class LootPlannerTest extends PluginTestBase {

    private static ItemStack[] empty() {
        return new ItemStack[GraveItem.RESTORABLE_SLOTS];
    }

    private static int total(final ItemStack[] inventory, final Material material) {
        int sum = 0;
        for (final ItemStack stack : inventory) {
            if (stack != null && stack.getType() == material) {
                sum += stack.getAmount();
            }
        }
        return sum;
    }

    @Test
    void ownerGetsEverythingBackIntoTheOriginalSlotsIncludingArmorAndOffhand() {
        final List<GraveItem> items = List.of(
            new GraveItem(3, new ItemStack(Material.DIAMOND_SWORD)),
            new GraveItem(39, new ItemStack(Material.DIAMOND_HELMET)),
            new GraveItem(36, new ItemStack(Material.DIAMOND_BOOTS)),
            new GraveItem(40, new ItemStack(Material.SHIELD)),
            new GraveItem(20, new ItemStack(Material.TORCH, 40)));
        final LootPlanner.Result result = LootPlanner.plan(empty(), items, true);
        final ItemStack[] inv = result.inventory();
        assertEquals(Material.DIAMOND_SWORD, inv[3].getType());
        assertEquals(Material.DIAMOND_HELMET, inv[39].getType());
        assertEquals(Material.DIAMOND_BOOTS, inv[36].getType());
        assertEquals(Material.SHIELD, inv[40].getType());
        assertEquals(40, inv[20].getAmount());
        assertEquals(List.of(), result.remaining());
        assertEquals(5, result.taken().size());
    }

    @Test
    void occupiedSlotsAreNeverOverwritten() {
        final ItemStack[] before = empty();
        before[3] = new ItemStack(Material.STONE, 5);
        before[39] = new ItemStack(Material.LEATHER_HELMET);
        final List<GraveItem> items = List.of(new GraveItem(3, new ItemStack(Material.DIAMOND_SWORD)),
            new GraveItem(39, new ItemStack(Material.DIAMOND_HELMET)));
        final ItemStack[] inv = LootPlanner.plan(before, items, true).inventory();
        assertEquals(Material.STONE, inv[3].getType(), "kept");
        assertEquals(Material.LEATHER_HELMET, inv[39].getType(), "the worn helmet stays");
        assertEquals(Material.DIAMOND_SWORD, inv[0].getType(), "first free storage slot");
        assertEquals(Material.DIAMOND_HELMET, inv[1].getType(), "armor goes into storage when its slot is taken");
    }

    @Test
    void trustedPlayersNeverGetArmorEquippedOrSlotsRestored() {
        final List<GraveItem> items = List.of(new GraveItem(39, new ItemStack(Material.DIAMOND_HELMET)),
            new GraveItem(8, new ItemStack(Material.BREAD, 3)));
        final ItemStack[] inv = LootPlanner.plan(empty(), items, false).inventory();
        assertNull(inv[39]);
        assertEquals(Material.DIAMOND_HELMET, inv[0].getType());
        assertEquals(Material.BREAD, inv[1].getType());
        for (int i = 36; i < GraveItem.RESTORABLE_SLOTS; i++) {
            assertNull(inv[i], "slot " + i);
        }
    }

    @Test
    void mergesOntoMatchingStacksBeforeUsingEmptySlots() {
        final ItemStack[] before = empty();
        before[5] = new ItemStack(Material.COBBLESTONE, 60);
        final LootPlanner.Result result = LootPlanner.plan(before, List.of(new GraveItem(GraveItem.NO_SLOT,
            new ItemStack(Material.COBBLESTONE, 10))), false);
        assertEquals(64, result.inventory()[5].getAmount());
        assertEquals(6, result.inventory()[0].getAmount());
        assertEquals(10, total(result.inventory(), Material.COBBLESTONE) - 60);
    }

    @Test
    void whatDoesNotFitStaysInTheGraveWithItsSlot() {
        final ItemStack[] before = empty();
        for (int i = 0; i < LootPlanner.STORAGE_SLOTS; i++) {
            before[i] = new ItemStack(Material.DIRT, 64);
        }
        before[7] = new ItemStack(Material.ARROW, 50);
        final List<GraveItem> items = List.of(new GraveItem(12, new ItemStack(Material.ARROW, 20)),
            new GraveItem(13, new ItemStack(Material.GOLD_INGOT, 5)));
        final LootPlanner.Result result = LootPlanner.plan(before, items, true);
        assertEquals(64, result.inventory()[7].getAmount(), "14 arrows fit onto the existing stack");
        assertEquals(2, result.remaining().size());
        assertEquals(new GraveItem(12, new ItemStack(Material.ARROW, 6)).item(), result.remaining().get(0).item());
        assertEquals(12, result.remaining().get(0).slot());
        assertEquals(5, result.remaining().get(1).item().getAmount());
        assertTrue(result.tookAnything());
        assertEquals(1, result.taken().size());
        assertEquals(14, result.taken().getFirst().getAmount());
    }

    @Test
    void fullInventoryTakesNothing() {
        final ItemStack[] before = empty();
        for (int i = 0; i < LootPlanner.STORAGE_SLOTS; i++) {
            before[i] = new ItemStack(Material.DIRT, 64);
        }
        final LootPlanner.Result result = LootPlanner.plan(before, List.of(new GraveItem(GraveItem.NO_SLOT, new ItemStack(Material.STONE))),
            false);
        assertFalse(result.tookAnything());
        assertEquals(1, result.remaining().size());
    }

    @Test
    void theInputIsNotChanged() {
        final ItemStack[] before = empty();
        before[0] = new ItemStack(Material.STONE, 10);
        final ItemStack grave = new ItemStack(Material.STONE, 10);
        LootPlanner.plan(before, List.of(new GraveItem(GraveItem.NO_SLOT, grave)), false);
        assertEquals(10, before[0].getAmount());
        assertEquals(10, grave.getAmount());
    }
}
