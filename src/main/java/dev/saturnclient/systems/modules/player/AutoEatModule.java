package dev.saturnclient.systems.modules.player;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.HeartsSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.bots.PvpBotModule;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Set;

/** Eats when hungry or hurt: picks the food that fits best, holds use, then switches back. */
public final class AutoEatModule extends Module {
    private static final int FULL = 20;
    private static final int RETRY_TICKS = 6;
    /** Foods that poison, starve or teleport you. */
    private static final Set<Item> BAD = Set.of(Items.ROTTEN_FLESH, Items.SPIDER_EYE, Items.POISONOUS_POTATO,
            Items.PUFFERFISH, Items.CHORUS_FRUIT, Items.SUSPICIOUS_STEW, Items.CHICKEN);
    private final IntSetting hunger = addSetting(new IntSetting("Hunger", 14, 1, 19));
    private final BooleanSetting allowGapples = addSetting(new BooleanSetting("Allow gapples", false));
    private final HeartsSetting gappleHealth = addSetting(new HeartsSetting("Eat gapples below", 0, 0, 20) {
        @Override
        protected String formatValue(int value) {
            return value == 0 ? "Never" : super.formatValue(value);
        }
    });
    private final BooleanSetting inventory = addSetting(new BooleanSetting("Use inventory", true));
    private final BooleanSetting pauseInCombat = addSetting(new BooleanSetting("Pause in combat", true));
    private int previousSlot = -1;
    private InteractionHand hand;
    private int retry;

    public AutoEatModule() {
        super("Auto Eat", "Eats the best food you carry when you get hungry, or a golden apple when you are hurt, then switches back to your item.", Category.PLAYER);
        gappleHealth.labelled("Golden apple below");
        inventory.labelled("Food from inventory");
    }

    @Override
    protected void onDisable() {
        stop(Minecraft.getInstance());
    }

    private static boolean gapple(ItemStack stack) {
        return stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE);
    }

    /** How well a food fits right now; negative means it is not wanted. */
    private float score(ItemStack stack, int missing, boolean hurt) {
        var food = stack.get(DataComponents.FOOD);
        if (stack.isEmpty() || food == null || !stack.has(DataComponents.CONSUMABLE) || BAD.contains(stack.getItem())) return -1;
        if (gapple(stack)) {
            if (hurt) return 1000 + (stack.is(Items.GOLDEN_APPLE) ? 1 : 0);
            return allowGapples.get() && missing > 0 ? 0 : -1;
        }
        if (missing <= 0) return -1;
        int wasted = Math.max(0, food.nutrition() - missing);
        return 100 + food.nutrition() + food.saturation() - wasted * 2;
    }

    private boolean edible(ItemStack stack, LocalPlayer player) {
        return score(stack, missing(player), hurt(player)) >= 0;
    }

    private int missing(LocalPlayer player) {
        int level = player.getFoodData().getFoodLevel();
        return level < hunger.get() ? FULL - level : 0;
    }

    private boolean hurt(LocalPlayer player) {
        return gappleHealth.get() > 0 && player.getHealth() <= gappleHealth.get()
                && !player.hasEffect(MobEffects.REGENERATION);
    }

    private void stop(Minecraft client) {
        var player = client.player;
        if (hand != null && client.options != null) {
            // Releasing the key makes vanilla stop the eating action.
            client.options.keyUse.setDown(false);
        }
        if (player != null && SlotSelection.owns(this, player.getInventory())) {
            SlotSelection.complete(this, previousSlot);
            SlotSelection.syncCarriedItem(client);
        }
        hand = null;
        previousSlot = -1;
        retry = 0;
    }

    @Override
    public void tick(Minecraft client) {
        var player = client.player;
        if (player == null || client.gui.screen() != null || player.isSpectator()) {
            // Any open screen (chat, chest, pause) cancels eating - it must not
            // start or continue behind a GUI.
            if (hand != null) stop(client);
            return;
        }
        var items = player.getInventory();
        // Never fight another module for the selected slot.
        if (SlotSelection.isOwned() && !SlotSelection.owns(this, items)) {
            if (hand != null) stop(client);
            return;
        }
        boolean wants = (player.getFoodData().getFoodLevel() < hunger.get() || hurt(player))
                && !player.getAbilities().instabuild;
        if (pauseInCombat.get() && client.options.keyAttack.isDown()) wants = false;
        if (!wants) {
            if (hand != null) stop(client);
            return;
        }
        if (hand != null) {
            // Ran out: let go of the key and give the slot back; the next tick looks for more food.
            if (!player.isUsingItem() && !edible(player.getItemInHand(hand), player)) stop(client);
            return;
        }
        if (player.isUsingItem()) return;
        start(client, player, items);
    }

    private void start(Minecraft client, LocalPlayer player, Inventory items) {
        int missing = missing(player);
        boolean hurt = hurt(player);
        float best = score(player.getOffhandItem(), missing, hurt);
        int slot = best >= 0 ? Inventory.SLOT_OFFHAND : -1;
        for (int i = 0; i < Inventory.getSelectionSize(); i++) {
            float score = score(items.getItem(i), missing, hurt);
            if (score > best) {
                best = score;
                slot = i;
            }
        }
        if (slot == Inventory.SLOT_OFFHAND) {
            hand = InteractionHand.OFF_HAND;
            return;
        }
        if (slot < 0) {
            slot = fetch(client, player, items, missing, hurt);
            if (slot < 0) return;
        }
        if (!SlotSelection.begin(this, items)) return;
        previousSlot = items.getSelectedSlot();
        SlotSelection.select(this, items, slot);
        SlotSelection.syncCarriedItem(client);
        hand = InteractionHand.MAIN_HAND;
    }

    /** Brings food from the inventory into the hotbar, to an empty slot when there is one. */
    private int fetch(Minecraft client, LocalPlayer player, Inventory items, int missing, boolean hurt) {
        // The bots look after their own supplies.
        if (!inventory.get() || PvpBotModule.running() || player.containerMenu != player.inventoryMenu) return -1;
        float best = -1;
        int from = -1;
        for (int i = Inventory.getSelectionSize(); i < items.getNonEquipmentItems().size(); i++) {
            float score = score(items.getItem(i), missing, hurt);
            if (score > best) {
                best = score;
                from = i;
            }
        }
        if (from < 0) return -1;
        int to = InventoryUtils.findHotbar(items, ItemStack::isEmpty);
        if (to < 0) to = InventoryUtils.spareHotbarSlot(items);
        return InventoryUtils.swapPlayerInventoryItem(client, from, to) ? to : -1;
    }

    /** Uses the food itself rather than the use key, which would open a chest or place a block in front of you. */
    @Override
    public void tickInput(Minecraft client) {
        var player = client.player;
        if (hand == null || player == null || client.gameMode == null || client.gui.screen() != null) return;
        if (!player.isUsingItem() && retry-- <= 0) {
            if (edible(player.getItemInHand(hand), player)) client.gameMode.useItem(player, hand);
            retry = RETRY_TICKS;
        }
        // Holding the key keeps vanilla eating; without a started use it would click the world instead.
        client.options.keyUse.setDown(player.isUsingItem() && player.getUsedItemHand() == hand);
    }
}
