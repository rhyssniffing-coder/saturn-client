package dev.saturnclient.systems.bots;

import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Set;

/**
 * Gets the food out for a meal. Kits keep their steak in the inventory because the hotbar is full, so it takes the place
 * of something that can wait, and goes back afterwards.
 */
final class BotMeal {
    /** Chicken and worse is not worth the time, and golden apples are for healing. */
    private static final int FILLING = 5;
    private static final Set<Item> UNFIT = Set.of(Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE, Items.CHORUS_FRUIT,
            Items.SUSPICIOUS_STEW, Items.ROTTEN_FLESH, Items.SPIDER_EYE, Items.PUFFERFISH, Items.POISONOUS_POTATO);

    private int stored = -1;
    private int borrowed = -1;

    private static boolean food(ItemStack stack) {
        var food = stack.get(DataComponents.FOOD);
        return food != null && food.nutrition() >= FILLING && !UNFIT.contains(stack.getItem());
    }

    static boolean carried(Minecraft client) {
        return BotInventory.owns(client, BotMeal::food);
    }

    boolean out() {
        return stored >= 0;
    }

    /** True once there is food in the hotbar. */
    boolean serve(Minecraft client) {
        if (BotInventory.hotbar(client, BotMeal::food)) return true;
        var inventory = client.player.getInventory();
        int from = InventoryUtils.findInventory(inventory, BotMeal::food);
        if (from < 0 || SlotSelection.isOwned()) return false;
        int to = InventoryUtils.findHotbar(inventory, ItemStack::isEmpty);
        // The totem in the offhand stays, and a shield is only up when it is in the offhand too.
        if (to < 0) to = InventoryUtils.findHotbar(inventory, stack -> stack.is(Items.TOTEM_OF_UNDYING) || stack.is(Items.SHIELD));
        if (to < 0) to = InventoryUtils.findHotbar(inventory, stack -> stack.is(Items.GOLDEN_APPLE));
        if (to < 0 || to == inventory.getSelectedSlot() || !InventoryUtils.swapPlayerInventoryItem(client, from, to)) return false;
        stored = from;
        borrowed = to;
        return true;
    }

    /** Puts the food back where it was. */
    void clear(Minecraft client) {
        if (stored < 0 || SlotSelection.isOwned()) return;
        var inventory = client.player.getInventory();
        if (food(inventory.getItem(borrowed)) && inventory.getSelectedSlot() != borrowed
                && !InventoryUtils.swapPlayerInventoryItem(client, stored, borrowed)) return;
        reset();
    }

    void reset() {
        stored = borrowed = -1;
    }
}
