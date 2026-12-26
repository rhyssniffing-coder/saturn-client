package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Eats a golden apple when health falls below a configurable threshold. The
 * selected hotbar slot is restored after eating, using the shared visible
 * slot-selection helper rather than hidden inventory swaps.
 */
public final class AutoGAppleModule extends Module {
    private final BooleanSetting whenPlayerAway = addSetting(new BooleanSetting("When Player Away", false));
    private final BooleanSetting eatEnchanted = addSetting(new BooleanSetting("Eat Enchanted", true));
    private final PercentSetting eatBelow = addSetting(new PercentSetting("Eat Below", 40));
    private final PercentSetting eatThreshold = addSetting(new PercentSetting("Eat Threshold", 60));
    private final ModeSetting eatUntil = addSetting(new ModeSetting("Eat Until", "Reaches Threshold",
            "Eat One", "Reaches Threshold", "Full Health"));
    private final IntSetting distanceThreshold = addSetting(new IntSetting("Distance Threshold", 6, 1, 30));
    /** A golden apple grants 4 absorption points; eating again while that shield
     * is up wastes the new absorption, so wait unless health is critical. */
    private final BooleanSetting respectAbsorption = addSetting(new BooleanSetting("Respect Absorption", true));
    private final PercentSetting emergencyBelow = addSetting(new PercentSetting("Emergency Below", 25));

    private boolean eating;
    /** Set after an apple when "Eat Until" asks for more than one. */
    private boolean continuing;
    private boolean useWasDown;
    private InteractionHand hand = InteractionHand.MAIN_HAND;
    private int originalSlot = -1;
    private int selectedSlot = -1;

    public AutoGAppleModule() {
        super("Auto GApple", "Eats golden apples when health drops below the threshold, without wasting absorption.", Category.COMBAT);
    }

    @Override
    protected void onDisable() {
        stopEating(Minecraft.getInstance());
        continuing = false;
    }

    @Override
    public void tick(Minecraft client) {
        if (client.player == null) stopEating(client);
    }

    @Override
    public void tickInput(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null || client.gameMode == null || !Gameplay.canAct(client)) return;

        if (eating) {
            if (!player.isUsingItem()) {
                finish(client);
                continuing = !eatUntil.get().equals("Eat One");
                return;
            }
            if (healthPercent(player) >= stopHealth()) {
                client.gameMode.releaseUsingItem(player);
                player.stopUsingItem();
                finish(client);
                continuing = false;
                return;
            }
            // Vanilla lets go of the apple as soon as the use key is up.
            client.options.keyUse.setDown(true);
            return;
        }

        if (continuing && healthPercent(player) >= stopHealth()) continuing = false;
        if (player.isUsingItem() || !continuing && healthPercent(player) > eatBelow.get()) return;
        if (respectAbsorption.get() && healthPercent(player) >= emergencyBelow.get()
                && player.getAbsorptionAmount() >= 4.0f) return;
        if (whenPlayerAway.get() && nearestPlayerDistance(client, player) <= distanceThreshold.get()) return;

        if (player.getOffhandItem().is(Items.GOLDEN_APPLE)
                || eatEnchanted.get() && player.getOffhandItem().is(Items.ENCHANTED_GOLDEN_APPLE)) {
            hand = InteractionHand.OFF_HAND;
            originalSlot = selectedSlot = -1;
            eating = startEating(client, player);
            return;
        }

        int slot = findGapple(player);
        if (slot < 0) return;
        var inventory = player.getInventory();
        if (!SlotSelection.begin(this, inventory)) return;

        int original = inventory.getSelectedSlot();
        if (!SlotSelection.select(this, inventory, slot)) {
            SlotSelection.complete(this, -1);
            return;
        }
        SlotSelection.syncCarriedItem(client);
        hand = InteractionHand.MAIN_HAND;
        originalSlot = original;
        selectedSlot = slot;
        if (startEating(client, player)) {
            eating = true;
        } else {
            finish(client);
        }
    }

    private boolean startEating(Minecraft client, LocalPlayer player) {
        if (!(client.gameMode.useItem(player, hand) instanceof InteractionResult.Success)) return false;
        useWasDown = client.options.keyUse.isDown();
        client.options.keyUse.setDown(true);
        return true;
    }

    private void finish(Minecraft client) {
        if (eating) client.options.keyUse.setDown(useWasDown);
        if (hand == InteractionHand.MAIN_HAND) {
            boolean restore = client.player != null
                    && SlotSelection.owns(this, client.player.getInventory())
                    && client.player.getInventory().getSelectedSlot() == selectedSlot;
            SlotSelection.complete(this, restore ? originalSlot : -1);
            if (restore) SlotSelection.syncCarriedItem(client);
        }
        eating = false;
        hand = InteractionHand.MAIN_HAND;
        originalSlot = selectedSlot = -1;
    }

    private void stopEating(Minecraft client) {
        LocalPlayer player = client.player;
        if (eating && player != null) {
            if (client.gameMode != null) client.gameMode.releaseUsingItem(player);
            player.stopUsingItem();
        }
        finish(client);
    }

    private int findGapple(LocalPlayer player) {
        return InventoryUtils.findHotbar(player.getInventory(), this::isGapple);
    }

    private boolean isGapple(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.is(Items.ENCHANTED_GOLDEN_APPLE)) return eatEnchanted.get();
        return stack.is(Items.GOLDEN_APPLE);
    }

    private double stopHealth() {
        return switch (eatUntil.get()) {
            case "Full Health" -> 100.0;
            case "Eat One" -> Double.MAX_VALUE;
            default -> Math.max(eatBelow.get(), eatThreshold.get());
        };
    }

    private static double healthPercent(LocalPlayer player) {
        float max = player.getMaxHealth();
        return max <= 0 ? 100.0 : player.getHealth() / max * 100.0;
    }

    private static double nearestPlayerDistance(Minecraft client, LocalPlayer self) {
        if (client.level == null) return Double.MAX_VALUE;
        double best = Double.MAX_VALUE;
        for (Player other : client.level.players()) {
            if (other == self || !other.isAlive()) continue;
            best = Math.min(best, self.distanceTo(other));
        }
        return best;
    }
}
