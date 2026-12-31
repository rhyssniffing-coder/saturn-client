package dev.saturnclient.systems.bots;

import dev.saturnclient.utils.player.InventoryUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.function.Predicate;

final class BotInventory {
    private static final int CHEST_MENU_SLOT = 6;
    private static final int TAKEOFF_HEIGHT = 7;

    private BotInventory() {
    }

    static boolean hotbar(Minecraft client, Item item) {
        return InventoryUtils.findHotbar(client.player.getInventory(), item) >= 0;
    }

    static boolean hotbar(Minecraft client, Predicate<ItemStack> matches) {
        return InventoryUtils.findHotbar(client.player.getInventory(), matches) >= 0;
    }

    static boolean elytra(ItemStack stack) {
        return stack.is(Items.ELYTRA) && LivingEntity.canGlideUsing(stack, EquipmentSlot.CHEST);
    }

    static boolean chestplate(ItemStack stack) {
        return stack.is(ItemTags.CHEST_ARMOR) && !stack.is(Items.ELYTRA);
    }

    static boolean wearingElytra(Minecraft client) {
        return elytra(client.player.getItemBySlot(EquipmentSlot.CHEST));
    }

    static int count(Minecraft client, Predicate<ItemStack> matches) {
        int count = 0;
        for (var stack : client.player.getInventory().getNonEquipmentItems()) if (matches.test(stack)) count += stack.getCount();
        return count;
    }

    static boolean owns(Minecraft client, Predicate<ItemStack> matches) {
        return InventoryUtils.findInventory(client.player.getInventory(), matches) >= 0;
    }

    /** In the hotbar, or movable to an empty hotbar slot. */
    static boolean reachable(Minecraft client, Predicate<ItemStack> matches) {
        return hotbar(client, matches) || owns(client, matches) && hotbar(client, ItemStack::isEmpty);
    }

    /** Has both an elytra and a chestplate to switch between, whichever of them is worn now. */
    static boolean flightArmor(Minecraft client) {
        return (wearingElytra(client) || reachable(client, BotInventory::elytra))
                && (chestplate(client.player.getItemBySlot(EquipmentSlot.CHEST)) || reachable(client, BotInventory::chestplate));
    }

    /** Room to take off: nothing solid in the blocks above the player. */
    static boolean openSky(Minecraft client) {
        BlockPos feet = client.player.blockPosition();
        for (int up = 2; up <= TAKEOFF_HEIGHT; up++) if (!BotNavigator.empty(client.level, feet.above(up))) return false;
        return true;
    }

    /** Puts a matching item from the hotbar on the chest, fetching it into an empty hotbar slot first if needed. */
    static boolean wear(Minecraft client, Predicate<ItemStack> matches) {
        var player = client.player;
        if (client.gameMode == null || player.containerMenu != player.inventoryMenu
                || !player.inventoryMenu.getCarried().isEmpty()) return false;
        var inventory = player.getInventory();
        int slot = InventoryUtils.findHotbar(inventory, matches);
        if (slot < 0) {
            int stored = InventoryUtils.findInventory(inventory, matches);
            int empty = InventoryUtils.findHotbar(inventory, ItemStack::isEmpty);
            if (stored < 0 || empty < 0 || !InventoryUtils.swapPlayerInventoryItem(client, stored, empty)) return false;
            slot = empty;
        }
        client.gameMode.handleContainerInput(player.inventoryMenu.containerId, CHEST_MENU_SLOT, slot,
                ContainerInput.SWAP, player);
        return matches.test(player.getItemBySlot(EquipmentSlot.CHEST));
    }

    /** Swaps a matching item into the offhand. */
    static boolean offhand(Minecraft client, Predicate<ItemStack> matches) {
        var player = client.player;
        if (matches.test(player.getOffhandItem())) return true;
        if (!player.inventoryMenu.getCarried().isEmpty()) return false;
        int slot = InventoryUtils.findInventory(player.getInventory(), matches);
        return slot >= 0 && InventoryUtils.swapPlayerInventoryItem(client, slot, Inventory.SLOT_OFFHAND);
    }
}
