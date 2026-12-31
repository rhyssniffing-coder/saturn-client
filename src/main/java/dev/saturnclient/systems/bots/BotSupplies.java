package dev.saturnclient.systems.bots;

import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.ShulkerBoxBlock;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Keeps the kit of a bot in the hotbar and knows which carried shulker box can top it up. */
final class BotSupplies {
    private static final int HOTBAR = 9;
    private static final int NEARLY_EMPTY = 3;

    /**
     * One kind of item a bot fights with.
     *
     * @param hotbar how many hotbar slots it may fill, 0 to leave it in the inventory
     * @param low    regear when this many items or fewer are left
     * @param want   how many slots of it to take out of a shulker box
     * @param urgent worth leaving a fight for
     */
    record Need(String name, Predicate<ItemStack> item, int hotbar, int low, int want, boolean urgent) {
        boolean matches(ItemStack stack) {
            return !stack.isEmpty() && item.test(stack);
        }
    }

    private final Map<String, Integer> lastSlots = new HashMap<>();

    static boolean splash(ItemStack stack, Holder<MobEffect> wanted) {
        return strength(stack, wanted) >= 0;
    }

    /** Level of an effect in a splash potion, counting from 0, or -1 when it is not in there. */
    static int strength(ItemStack stack, Holder<MobEffect> wanted) {
        if (!stack.is(Items.SPLASH_POTION)) return -1;
        var contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents == null) return -1;
        for (var effect : contents.getAllEffects()) if (effect.getEffect().equals(wanted)) return effect.getAmplifier();
        return -1;
    }

    static boolean shulker(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item && item.getBlock() instanceof ShulkerBoxBlock;
    }

    void reset() {
        lastSlots.clear();
    }

    /** Moves at most one stack from the inventory into the hotbar. Returns true when it moved something. */
    boolean refill(Minecraft client, List<Need> needs) {
        var player = client.player;
        if (SlotSelection.isOwned() || player.isUsingItem() || player.containerMenu != player.inventoryMenu
                || !player.inventoryMenu.getCarried().isEmpty()) return false;
        var inventory = player.getInventory();
        for (Need need : needs) {
            if (need.hotbar() == 0) continue;
            int slots = 0;
            int smallest = -1;
            for (int slot = 0; slot < HOTBAR; slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (!need.matches(stack)) continue;
                slots++;
                lastSlots.put(need.name(), slot);
                if (smallest < 0 || stack.getCount() < inventory.getItem(smallest).getCount()) smallest = slot;
            }
            int stored = largest(inventory, need);
            if (stored < 0) continue;
            int target = -1;
            if (slots == 0) {
                target = freeSlot(inventory, needs, lastSlots.getOrDefault(need.name(), -1));
                if (target < 0 && inventory.getItem(stored).is(Items.SPLASH_POTION)) {
                    // A full hotbar must not keep strength out: pearls or bottles make room until it is thrown.
                    stored = missingBuff(client.player, need);
                    if (stored >= 0) target = InventoryUtils.findHotbar(inventory, stack -> stack.is(Items.ENDER_PEARL) || stack.is(Items.EXPERIENCE_BOTTLE));
                }
            } else if (inventory.getItem(smallest).getMaxStackSize() > 1
                    && inventory.getItem(smallest).getCount() <= NEARLY_EMPTY
                    && inventory.getItem(stored).getCount() > inventory.getItem(smallest).getCount()) {
                target = smallest;
            } else if (slots < need.hotbar() && empty(inventory, 0, HOTBAR) > 1) {
                // One hotbar slot stays free: armor swaps go through it.
                target = InventoryUtils.findHotbar(inventory, ItemStack::isEmpty);
            }
            if (target >= 0) return InventoryUtils.swapPlayerInventoryItem(client, stored, target);
        }
        return false;
    }

    /** A stored potion of this kind with an effect the player does not have right now, or -1. */
    private static int missingBuff(LocalPlayer player, Need need) {
        var inventory = player.getInventory();
        for (int slot = HOTBAR; slot < inventory.getNonEquipmentItems().size(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            var contents = need.matches(stack) ? stack.get(DataComponents.POTION_CONTENTS) : null;
            if (contents == null) continue;
            for (var effect : contents.getAllEffects()) if (effect.getDuration() > 20 && !player.hasEffect(effect.getEffect())) return slot;
        }
        return -1;
    }

    /** The slot the item was in before, an empty one, or one holding nothing the bot needs. -1 when all are in use. */
    static int freeSlot(Inventory inventory, List<Need> needs, int preferred) {
        if (preferred >= 0 && inventory.getItem(preferred).isEmpty()) return preferred;
        int empty = InventoryUtils.findHotbar(inventory, ItemStack::isEmpty);
        return empty >= 0 ? empty : InventoryUtils.findHotbar(inventory, stack -> !keeps(stack, needs));
    }

    private static boolean keeps(ItemStack stack, List<Need> needs) {
        for (Need need : needs) if (need.matches(stack)) return true;
        return stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES) || stack.is(ItemTags.PICKAXES) || stack.is(Items.MACE)
                || stack.is(Items.TOTEM_OF_UNDYING) || stack.is(Items.SHIELD) || stack.is(Items.BOW) || stack.is(Items.CROSSBOW)
                || stack.has(DataComponents.KINETIC_WEAPON) || stack.has(DataComponents.FOOD);
    }

    private static int largest(Inventory inventory, Need need) {
        int best = -1;
        for (int slot = HOTBAR; slot < inventory.getNonEquipmentItems().size(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (need.matches(stack) && (best < 0 || stack.getCount() > inventory.getItem(best).getCount())) best = slot;
        }
        return best;
    }

    static int empty(Inventory inventory, int from, int to) {
        int empty = 0;
        for (int slot = from; slot < to; slot++) if (inventory.getItem(slot).isEmpty()) empty++;
        return empty;
    }

    static int stacks(Inventory inventory, Need need) {
        int stacks = need.matches(inventory.getItem(Inventory.SLOT_OFFHAND)) ? 1 : 0;
        for (var stack : inventory.getNonEquipmentItems()) if (need.matches(stack)) stacks++;
        return stacks;
    }

    private static int count(Inventory inventory, Need need) {
        ItemStack offhand = inventory.getItem(Inventory.SLOT_OFFHAND);
        int count = need.matches(offhand) ? offhand.getCount() : 0;
        for (var stack : inventory.getNonEquipmentItems()) if (need.matches(stack)) count += stack.getCount();
        return count;
    }

    record Regear(Need need, int slot) {
    }

    /** The first item that is running out and that a carried shulker box still holds, or null. */
    static Regear regear(Minecraft client, List<Need> needs) {
        var inventory = client.player.getInventory();
        if (InventoryUtils.findInventory(inventory, BotSupplies::shulker) < 0) return null;
        for (Need need : needs) {
            if (need.want() == 0 || count(inventory, need) > need.low()) continue;
            int slot = InventoryUtils.findInventory(inventory, stack -> holds(stack, need));
            if (slot >= 0) return new Regear(need, slot);
        }
        return null;
    }

    private static boolean holds(ItemStack stack, Need need) {
        if (!shulker(stack)) return false;
        var contents = stack.get(DataComponents.CONTAINER);
        return contents != null && contents.nonEmptyItemCopyStream().anyMatch(need::matches);
    }
}
