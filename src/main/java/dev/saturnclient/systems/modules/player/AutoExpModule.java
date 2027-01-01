package dev.saturnclient.systems.modules.player;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.Category;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;

public final class AutoExpModule extends ThrowDownModule {
    private static final int PRIORITY = -100;
    private static final EquipmentSlot[] WORN = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
            EquipmentSlot.OFFHAND};
    private final PercentSetting durability = addSetting(new PercentSetting("Durability", 50));
    private final BooleanSetting offhand = new BooleanSetting("Repair offhand", true);
    private boolean repairing;

    public AutoExpModule() {
        super("Auto EXP", "Throws experience bottles to repair your armor and the shield in your offhand, then goes back to your item.",
                Category.PLAYER, PRIORITY);
        durability.labelled("Repair below");
        addThrowSettings(1);
        addSetting(offhand);
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        repairing = false;
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        repairing = false;
    }

    @Override
    protected boolean throwable(LocalPlayer player, ItemStack stack) {
        return stack.is(Items.EXPERIENCE_BOTTLE);
    }

    @Override
    protected boolean wanted(LocalPlayer player) {
        boolean anyMending = false;
        boolean low = false;
        for (EquipmentSlot slot : WORN) {
            if (slot == EquipmentSlot.OFFHAND && !offhand.get()) continue;
            ItemStack stack = player.getItemBySlot(slot);
            if (!stack.isDamaged() || !mending(player, stack)) continue;
            anyMending = true;
            float left = 1 - (float) stack.getDamageValue() / stack.getMaxDamage();
            if (left * 100 < durability.get()) low = true;
        }
        if (!anyMending) repairing = false;
        else if (low) repairing = true;
        return repairing && carries(player);
    }

    private static boolean mending(LocalPlayer player, ItemStack stack) {
        var holder = player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.MENDING);
        return holder.map(enchantment -> EnchantmentHelper.getItemEnchantmentLevel(enchantment, stack) > 0).orElse(false);
    }
}
