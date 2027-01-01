package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.HeartsSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.bots.PvpBotModule;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.player.ThrowDownModule;
import dev.saturnclient.utils.player.InventoryUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;

import java.util.HashMap;
import java.util.Map;

/** Throws healing and buff potions at your feet, and brings new ones from the inventory into free hotbar slots. */
public final class AutoPotModule extends ThrowDownModule {
    private static final int PRIORITY = 6;
    /** A splash reaches you a moment after the throw; the same buff is not thrown again before that. */
    private static final int BUFF_WAIT = 30;
    private static final int HEAL_WAIT = 8;
    private final HeartsSetting health = addSetting(new HeartsSetting("Heal below", 10, 1, 20));
    private final BooleanSetting speed = addSetting(new BooleanSetting("Speed potions", false));
    private final BooleanSetting strength = addSetting(new BooleanSetting("Strength potions", false));
    private final BooleanSetting fire = addSetting(new BooleanSetting("Fire resistance potions", false));
    private final IntSetting renew = addSetting(new IntSetting("Renew buffs below", 3, 0, 30) {
        @Override
        protected String formatValue(int value) {
            return value == 0 ? "When gone" : value + "s";
        }
    });
    private final BooleanSetting onGround = addSetting(new BooleanSetting("Only near the ground", true));
    private final BooleanSetting refill = addSetting(new BooleanSetting("Refill hotbar", true));
    private final Map<Holder<MobEffect>, Integer> thrownAt = new HashMap<>();
    private int refillWait;

    public AutoPotModule() {
        super("Auto Pot", "Throws a splash healing potion at your feet when your health is low, and buff potions when they run out.",
                Category.COMBAT, PRIORITY);
        renew.visibleWhen(() -> speed.get() || strength.get() || fire.get());
        addThrowSettings(HEAL_WAIT);
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        thrownAt.clear();
        refillWait = 0;
    }

    @Override
    public void tick(Minecraft client) {
        super.tick(client);
        if (client.player != null && refill.get()) refill(client, client.player);
    }

    private void refill(Minecraft client, LocalPlayer player) {
        // Only with no screen open: moving potions around under the cursor would be in the way.
        if (--refillWait > 0 || client.gui.screen() != null || PvpBotModule.running() || player.containerMenu != player.inventoryMenu) return;
        refillWait = 4;
        var items = player.getInventory();
        if (InventoryUtils.findHotbar(items, AutoPotModule::heals) >= 0 && !anyEmpty(player)) return;
        int from = -1;
        for (int slot = 9; slot < items.getNonEquipmentItems().size() && from < 0; slot++) {
            if (heals(items.getItem(slot))) from = slot;
        }
        int empty = InventoryUtils.findHotbar(items, ItemStack::isEmpty);
        if (from >= 0 && empty >= 0 && empty != items.getSelectedSlot()) InventoryUtils.swapPlayerInventoryItem(client, from, empty);
    }

    private static boolean anyEmpty(LocalPlayer player) {
        return InventoryUtils.findHotbar(player.getInventory(), ItemStack::isEmpty) >= 0;
    }

    private static boolean gives(ItemStack stack, Holder<MobEffect> effect) {
        if (!stack.is(Items.SPLASH_POTION)) return false;
        for (var instance : stack.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY).getAllEffects()) {
            if (instance.is(effect)) return true;
        }
        return false;
    }

    private static boolean heals(ItemStack stack) {
        return gives(stack, MobEffects.INSTANT_HEALTH);
    }

    private boolean hurt(LocalPlayer player) {
        return player.getHealth() <= health.get() && player.getHealth() < player.getMaxHealth();
    }

    private boolean needs(LocalPlayer player, BooleanSetting wanted, Holder<MobEffect> effect) {
        if (!wanted.get()) return false;
        Integer last = thrownAt.get(effect);
        if (last != null && player.tickCount >= last && player.tickCount - last < BUFF_WAIT) return false;
        var active = player.getEffect(effect);
        return active == null || !active.isInfiniteDuration() && active.getDuration() < renew.get() * 20;
    }

    @Override
    protected boolean throwable(LocalPlayer player, ItemStack stack) {
        if (hurt(player)) return heals(stack);
        return needs(player, speed, MobEffects.SPEED) && gives(stack, MobEffects.SPEED)
                || needs(player, strength, MobEffects.STRENGTH) && gives(stack, MobEffects.STRENGTH)
                || needs(player, fire, MobEffects.FIRE_RESISTANCE) && gives(stack, MobEffects.FIRE_RESISTANCE);
    }

    @Override
    protected void thrown(LocalPlayer player, ItemStack stack) {
        for (var instance : stack.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY).getAllEffects()) {
            thrownAt.put(instance.getEffect(), player.tickCount);
        }
    }

    @Override
    protected boolean wanted(LocalPlayer player) {
        if (player.getAbilities().instabuild || onGround.get() && !player.onGround() && !nearGround(player)) return false;
        return carries(player);
    }

    /** From higher up the potion breaks too far below you to do much. */
    private static boolean nearGround(LocalPlayer player) {
        return player.level().getBlockCollisions(player, player.getBoundingBox().expandTowards(0, -1.5, 0)).iterator().hasNext();
    }
}
