package dev.saturnclient.systems.modules.player;

import dev.saturnclient.mixin.KeyMappingAccessor;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.utils.player.SlotSelection;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Eats when hungry: picks food from the offhand/hotbar, holds use, then switches back. */
public final class AutoEatModule extends Module {
    private final IntSetting hunger = addSetting(new IntSetting("Hunger", 14, 1, 19));
    private final BooleanSetting allowGapples = addSetting(new BooleanSetting("Allow gapples", false));
    private final BooleanSetting pauseInCombat = addSetting(new BooleanSetting("Pause in combat", true));
    private int previousSlot = -1;
    private boolean eating;
    private int clickCooldown;

    public AutoEatModule() {
        super("Auto Eat", "Eats when you get hungry, then switches back to your item.", Category.PLAYER);
    }

    @Override
    protected void onDisable() {
        stop(Minecraft.getInstance());
    }

    private boolean edible(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.get(DataComponents.FOOD) == null) {
            return false;
        }
        if (stack.is(Items.ROTTEN_FLESH) || stack.is(Items.SPIDER_EYE) || stack.is(Items.POISONOUS_POTATO)
                || stack.is(Items.PUFFERFISH) || stack.is(Items.CHORUS_FRUIT) || stack.is(Items.SUSPICIOUS_STEW)) {
            return false;
        }
        return allowGapples.get() || !(stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE));
    }

    private void stop(Minecraft client) {
        if (eating && client.options != null) {
            // Releasing the key makes vanilla stop the eating action.
            client.options.keyUse.setDown(false);
        }
        if (previousSlot >= 0 && client.player != null) {
            var inventory = client.player.getInventory();
            if (SlotSelection.owns(this, inventory)) {
                SlotSelection.complete(this, previousSlot);
                SlotSelection.syncCarriedItem(client);
            } else {
                inventory.setSelectedSlot(previousSlot);
            }
        } else if (client.player != null && SlotSelection.owns(this, client.player.getInventory())) {
            SlotSelection.complete(this, -1);
        }
        eating = false;
        previousSlot = -1;
        clickCooldown = 0;
    }

    @Override
    public void tick(Minecraft client) {
        if (client.player == null || client.gui.screen() != null) {
            // Any open screen (chat, chest, pause) cancels eating - it must not
            // start or continue behind a GUI.
            if (eating) stop(client);
            return;
        }
        var inventory = client.player.getInventory();
        // Never fight another module for the selected slot.
        if (SlotSelection.isOwned() && !SlotSelection.owns(this, inventory)) {
            if (eating) stop(client);
            return;
        }
        boolean hungry = client.player.getFoodData().getFoodLevel() < hunger.get()
                && !client.player.getAbilities().instabuild;
        if (pauseInCombat.get() && client.options.keyAttack.isDown()) {
            hungry = false;
        }
        if (!hungry) {
            if (eating) stop(client);
            return;
        }
        if (!eating) {
            if (edible(client.player.getOffhandItem())) {
                previousSlot = -1; // offhand: the selected slot never changes
                eating = true;
            } else {
                int best = -1;
                for (int i = 0; i < 9; i++) {
                    if (edible(inventory.getItem(i))) {
                        best = i;
                        break;
                    }
                }
                if (best == -1) {
                    return;
                }
                if (!SlotSelection.begin(this, inventory)) {
                    return;
                }
                previousSlot = inventory.getSelectedSlot();
                SlotSelection.select(this, inventory, best);
                SlotSelection.syncCarriedItem(client);
                eating = true;
            }
            clickCooldown = 0;
        }
        // Holding the key only KEEPS vanilla using an item; starting the use
        // needs a click count, which no key event will deliver here.
        client.options.keyUse.setDown(true);
        boolean holdingFood = edible(client.player.getOffhandItem()) || edible(client.player.getMainHandItem());
        if (!holdingFood) {
            // Ran out: let go of the key and give the slot back; the next tick looks for more food.
            stop(client);
            return;
        }
        if (!client.player.isUsingItem() && clickCooldown-- <= 0) {
            ((KeyMappingAccessor) client.options.keyUse).saturn$setPendingClicks(
                    ((KeyMappingAccessor) client.options.keyUse).saturn$getPendingClicks() + 1);
            clickCooldown = 6;
        }
    }
}
