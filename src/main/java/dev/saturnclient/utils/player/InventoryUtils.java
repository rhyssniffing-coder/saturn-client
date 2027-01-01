package dev.saturnclient.utils.player;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.function.Predicate;

public final class InventoryUtils {
    private InventoryUtils() {
    }

    public static int findHotbar(Inventory inventory, Item item) {
        return findHotbar(inventory, stack -> stack.is(item));
    }

    public static int findHotbar(Inventory inventory, Predicate<ItemStack> matches) {
        return find(inventory, Inventory.getSelectionSize(), matches);
    }

    public static int findInventory(Inventory inventory, Item item) {
        return findInventory(inventory, stack -> stack.is(item));
    }

    public static int findInventory(Inventory inventory, Predicate<ItemStack> matches) {
        return find(inventory, inventory.getNonEquipmentItems().size(), matches);
    }

    /**
     * A hotbar slot that can make room: an empty one, then the last one holding neither a weapon, a tool, a totem
     * nor the item in your hand.
     */
    public static int spareHotbarSlot(Inventory inventory) {
        int empty = findHotbar(inventory, ItemStack::isEmpty);
        if (empty >= 0) return empty;
        for (int slot = Inventory.getSelectionSize() - 1; slot >= 0; slot--) {
            var stack = inventory.getItem(slot);
            if (slot != inventory.getSelectedSlot() && !stack.isDamageableItem()
                    && !stack.is(net.minecraft.world.item.Items.TOTEM_OF_UNDYING)) return slot;
        }
        return Inventory.getSelectionSize() - 1;
    }

    /** Brings an item from the inventory into the hotbar and returns its new slot, or -1. */
    public static int fetch(Minecraft client, Item item) {
        return fetch(client, stack -> stack.is(item));
    }

    public static int fetch(Minecraft client, Predicate<ItemStack> matches) {
        if (client.player == null || SlotSelection.isOwned()) return -1;
        var inventory = client.player.getInventory();
        int from = findInventory(inventory, matches);
        if (from < 0 || Inventory.isHotbarSlot(from)) return from;
        int to = spareHotbarSlot(inventory);
        return swapPlayerInventoryItem(client, from, to) ? to : -1;
    }

    /**
     * Exchanges what you wear in {@code armor} (a slot of the player's own menu, 5 to 8) with a stack from your
     * inventory, as number keys in the inventory screen do. Needs the player's own menu.
     */
    public static boolean swapArmor(Minecraft client, int inventorySlot, int armor) {
        var player = client.player;
        if (player == null || client.gameMode == null || player.containerMenu != player.inventoryMenu
                || !player.containerMenu.getCarried().isEmpty()) return false;
        int id = player.inventoryMenu.containerId;
        if (Inventory.isHotbarSlot(inventorySlot)) {
            client.gameMode.handleContainerInput(id, armor, inventorySlot, ContainerInput.SWAP, player);
            return true;
        }
        int hotbar = player.getInventory().getSelectedSlot();
        client.gameMode.handleContainerInput(id, inventorySlot, hotbar, ContainerInput.SWAP, player);
        client.gameMode.handleContainerInput(id, armor, hotbar, ContainerInput.SWAP, player);
        client.gameMode.handleContainerInput(id, inventorySlot, hotbar, ContainerInput.SWAP, player);
        return true;
    }

    private static int find(Inventory inventory, int size, Predicate<ItemStack> matches) {
        for (int slot = 0; slot < size; slot++) {
            if (matches.test(inventory.getItem(slot))) {
                return slot;
            }
        }
        return -1;
    }

    public static boolean swapInventoryItem(Minecraft client, int inventorySlot, int hotbarSlot) {
        if (client.player == null || client.gameMode == null) {
            return false;
        }
        var menu = client.player.containerMenu;
        for (int index = 0; index < menu.slots.size(); index++) {
            var slot = menu.slots.get(index);
            if (slot.container == client.player.getInventory() && slot.getContainerSlot() == inventorySlot) {
                client.gameMode.handleContainerInput(menu.containerId, index, hotbarSlot, ContainerInput.SWAP, client.player);
                return true;
            }
        }
        return false;
    }

    public static boolean swapPlayerInventoryItem(Minecraft client, int inventorySlot, int hotbarSlot) {
        return client.player != null && client.player.containerMenu == client.player.inventoryMenu
                && swapInventoryItem(client, inventorySlot, hotbarSlot);
    }
}
