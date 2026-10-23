package de.drhadrian.oGraves.ui;

import de.drhadrian.oGraves.command.Permissions;
import de.drhadrian.oGraves.grave.Grave;
import de.drhadrian.oGraves.support.PluginTestBase;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The chest menu of a grave: every click is cancelled, only taking an item and the navigation buttons do something. */
class GraveMenuTest extends PluginTestBase {

    private PlayerMock owner;
    private Grave grave;

    @BeforeEach
    void setUpGrave() {
        this.world.loadChunk(0, 0);
        this.owner = this.server.addPlayer("Owner");
        this.owner.addAttachment(this.plugin, Permissions.LOOT, true);
        this.owner.teleport(new Location(this.world, 0.5, 5, 0.5));
        // 50 stacks: more than one page
        final List<ItemStack> drops = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            drops.add(new ItemStack(i % 2 == 0 ? Material.STONE : Material.DIRT, 1 + i));
        }
        this.server.getPluginManager().callEvent(new PlayerDeathEvent(this.owner, DamageSource.builder(DamageType.GENERIC).build(),
            drops, 0, Component.text("died"), true));
        this.grave = this.service().registry().all().iterator().next();
        this.service().openMenu(this.owner, this.grave);
    }

    private InventoryView view() {
        return this.owner.getOpenInventory();
    }

    private Inventory top() {
        return this.view().getTopInventory();
    }

    private InventoryClickEvent click(final int rawSlot, final ClickType type, final InventoryAction action) {
        final InventoryClickEvent event = new InventoryClickEvent(this.view(),
            rawSlot < GraveMenus.SIZE ? InventoryType.SlotType.CONTAINER : InventoryType.SlotType.QUICKBAR, rawSlot, type, action);
        this.server.getPluginManager().callEvent(event);
        return event;
    }

    @Test
    void opensWithItemsFillerAndNavigation() {
        assertNotNull(this.service().menus().showing(this.owner, this.top()));
        assertEquals(Material.STONE, this.top().getItem(0).getType());
        assertEquals(Material.GRAY_STAINED_GLASS_PANE, this.top().getItem(GraveMenus.PAGE_SIZE).getType(), "back slot is filler on page 1");
        assertEquals(Material.GRAY_STAINED_GLASS_PANE, this.top().getItem(GraveMenus.PREVIOUS).getType(), "no previous page on page 1");
        assertEquals(Material.BARRIER, this.top().getItem(GraveMenus.CLOSE).getType());
        assertEquals(Material.ARROW, this.top().getItem(GraveMenus.NEXT).getType());
    }

    @Test
    void clickingAnItemTakesIt() {
        final InventoryClickEvent event = this.click(0, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertTrue(event.isCancelled(), "the click itself is always cancelled");
        assertEquals(49, this.grave.items().size());
        assertTrue(this.owner.getInventory().contains(Material.STONE, 1));
        assertEquals(Material.DIRT, this.top().getItem(0).getType(), "the menu shows what is left");
    }

    @Test
    void shiftClicksNumberKeysAndDoubleClicksAreHandledTheSameWay() {
        this.click(0, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);
        this.click(0, ClickType.NUMBER_KEY, InventoryAction.HOTBAR_SWAP);
        this.click(0, ClickType.DOUBLE_CLICK, InventoryAction.COLLECT_TO_CURSOR);
        assertEquals(47, this.grave.items().size(), "each took exactly one stack, nothing was duplicated");
        final int total = this.grave.itemCount() + java.util.Arrays.stream(this.owner.getInventory().getStorageContents())
            .filter(s -> s != null).mapToInt(ItemStack::getAmount).sum();
        assertEquals(50 * 51 / 2, total, "no item appeared or vanished");
    }

    @Test
    void clicksInTheOwnInventoryAndOnFillerDoNothing() {
        assertTrue(this.click(GraveMenus.SIZE + 3, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY).isCancelled());
        assertTrue(this.click(GraveMenus.PAGE_SIZE + 1, ClickType.LEFT, InventoryAction.PICKUP_ALL).isCancelled());
        assertEquals(50, this.grave.items().size());
    }

    @Test
    void draggingIsCancelled() {
        final InventoryDragEvent event = new InventoryDragEvent(this.view(), null, new ItemStack(Material.STONE), false,
            Map.of(1, new ItemStack(Material.STONE)));
        this.server.getPluginManager().callEvent(event);
        assertTrue(event.isCancelled());
    }

    @Test
    void pagesAndClose() {
        this.click(GraveMenus.NEXT, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertEquals(1, this.service().menus().menuOf(this.owner).page());
        assertEquals(Material.ARROW, this.top().getItem(GraveMenus.PREVIOUS).getType());
        assertEquals(Material.GRAY_STAINED_GLASS_PANE, this.top().getItem(GraveMenus.NEXT).getType(), "no further page");
        this.click(0, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertEquals(49, this.grave.items().size());
        assertEquals(47, this.grave.items().get(45).item().getAmount(), "page 2 started at the 46th stack, which was taken");
        this.click(GraveMenus.PREVIOUS, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertEquals(0, this.service().menus().menuOf(this.owner).page());
        this.click(GraveMenus.CLOSE, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertNull(this.service().menus().menuOf(this.owner));
    }

    @Test
    void twoViewersCantBothTakeTheLastItem() {
        final PlayerMock friend = this.server.addPlayer("Friend");
        friend.addAttachment(this.plugin, Permissions.LOOT, true);
        this.owner.addAttachment(this.plugin, Permissions.TRUST, true);
        this.service().trust(this.owner, this.grave, friend.getUniqueId(), friend.getName());
        // empty the grave down to one stack
        while (this.grave.items().size() > 1) {
            this.owner.getInventory().clear(); // the menu doesn't merge stacks, so keep room
            this.service().takeFromMenu(this.owner, this.grave.id(), 1, this.grave.items().get(1).item().clone());
        }
        this.owner.getInventory().clear();
        final ItemStack last = this.grave.items().getFirst().item().clone();
        this.service().openMenu(friend, this.grave);

        this.service().takeFromMenu(this.owner, this.grave.id(), 0, last);
        this.service().takeFromMenu(friend, this.grave.id(), 0, last);

        assertTrue(this.service().registry().isEmpty(), "the grave is gone after the owner emptied it");
        assertFalse(java.util.Arrays.stream(friend.getInventory().getContents()).anyMatch(s -> s != null && s.isSimilar(last)),
            "the friend got nothing");
        assertNull(this.service().menus().menuOf(friend), "the friend's menu was closed");
    }

    @Test
    void untrustedPlayersAreRefusedEvenWithAStaleMenu() {
        final PlayerMock friend = this.server.addPlayer("Friend");
        friend.addAttachment(this.plugin, Permissions.LOOT, true);
        this.owner.addAttachment(this.plugin, Permissions.TRUST, true);
        this.service().trust(this.owner, this.grave, friend.getUniqueId(), friend.getName());
        this.service().openMenu(friend, this.grave);
        this.grave.untrust(friend.getUniqueId()); // e.g. changed by another command meanwhile
        this.service().takeFromMenu(friend, this.grave.id(), 0, this.grave.items().getFirst().item().clone());
        assertEquals(50, this.grave.items().size());
    }

    @Test
    void menusCloseOnReloadAndDisable() {
        this.plugin.reload();
        assertNull(this.service().menus().menuOf(this.owner));
        this.service().openMenu(this.owner, this.grave);
        final Inventory menu = this.top();
        this.server.getPluginManager().disablePlugin(this.plugin);
        assertFalse(this.owner.getOpenInventory().getTopInventory() == menu, "the menu was closed");
    }
}
