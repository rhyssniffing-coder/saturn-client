package dev.saturnclient.systems.modules.player;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.bots.PvpBotModule;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.player.InventoryUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;

/** Puts on the best armor you carry, one piece at a time. */
public final class AutoArmorModule extends Module {
    /** The armor slots of the player's own menu, from head to feet. */
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final int FIRST_MENU_SLOT = 5;
    private final IntSetting delay = addSetting(new IntSetting("Delay", 4, 0, 20) {
        @Override
        protected String formatValue(int value) {
            return value == 1 ? "1 tick" : value + " ticks";
        }
    });
    private final BooleanSetting onlyInventory = addSetting(new BooleanSetting("Only in inventory", false));
    private final BooleanSetting whileMoving = addSetting(new BooleanSetting("While moving", true));
    private final BooleanSetting keepElytra = addSetting(new BooleanSetting("Keep elytra on", true));
    private final IntSetting saveBelow = addSetting(new IntSetting("Take off below", 0, 0, 30) {
        @Override
        protected String formatValue(int value) {
            return value == 0 ? "Never" : value + "%";
        }
    });
    private int wait;

    public AutoArmorModule() {
        super("Auto Armor", "Puts on the best armor from your inventory, and can swap out a piece before it breaks.", Category.PLAYER);
    }

    @Override
    public void tick(Minecraft client) {
        var player = client.player;
        if (player == null || client.gameMode == null || wait-- > 0) return;
        wait = 0;
        boolean inventory = client.gui.screen() instanceof InventoryScreen;
        if (!inventory && (onlyInventory.get() || client.gui.screen() != null)) return;
        if (!player.isAlive() || player.isSpectator() || player.isUsingItem() || PvpBotModule.running()
                || player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty()) return;
        if (!whileMoving.get() && player.getDeltaMovement().horizontalDistanceSqr() > 1.0e-4) return;
        for (int i = 0; i < SLOTS.length; i++) {
            int better = better(player, SLOTS[i]);
            if (better < 0 || !InventoryUtils.swapArmor(client, better, FIRST_MENU_SLOT + i)) continue;
            wait = delay.get();
            return;
        }
    }

    /** Where a better piece for this slot lies, or -1. */
    private int better(LocalPlayer player, EquipmentSlot slot) {
        ItemStack worn = player.getItemBySlot(slot);
        if (keepElytra.get() && worn.has(DataComponents.GLIDER) || level(player, worn, Enchantments.BINDING_CURSE) > 0) return -1;
        double best = value(player, worn, slot);
        int found = -1;
        var items = player.getInventory().getNonEquipmentItems();
        for (int i = 0; i < items.size(); i++) {
            ItemStack stack = items.get(i);
            var equippable = stack.get(DataComponents.EQUIPPABLE);
            if (equippable == null || equippable.slot() != slot || stack.has(DataComponents.GLIDER)
                    || level(player, stack, Enchantments.BINDING_CURSE) > 0) continue;
            double value = value(player, stack, slot);
            if (value > best + 1.0e-3) {
                best = value;
                found = i;
            }
        }
        return found;
    }

    /** Protection first, then toughness and enchantments; what is nearly broken counts for little. */
    private double value(LocalPlayer player, ItemStack stack, EquipmentSlot slot) {
        if (stack.isEmpty()) return 0;
        double[] sum = {0};
        stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).forEach(slot, (attribute, modifier) -> {
            if (attribute.is(Attributes.ARMOR)) sum[0] += modifier.amount() * 4;
            else if (attribute.is(Attributes.ARMOR_TOUGHNESS)) sum[0] += modifier.amount() * 2;
            else if (attribute.is(Attributes.KNOCKBACK_RESISTANCE)) sum[0] += modifier.amount() * 5;
        });
        // A pumpkin or a mob head protects nothing and is not armor.
        if (sum[0] <= 0) return 0;
        double value = 1 + sum[0] + level(player, stack, Enchantments.PROTECTION) * 4
                + (level(player, stack, Enchantments.BLAST_PROTECTION) + level(player, stack, Enchantments.FIRE_PROTECTION)
                + level(player, stack, Enchantments.PROJECTILE_PROTECTION)) * 1.5
                + level(player, stack, Enchantments.FEATHER_FALLING) * 1.5
                + level(player, stack, Enchantments.UNBREAKING) * 0.3 + level(player, stack, Enchantments.MENDING) * 0.5;
        if (stack.isDamageableItem()) {
            double left = 1 - (double) stack.getDamageValue() / stack.getMaxDamage();
            if (left * 100 < saveBelow.get()) return 0.5 + left / 10;
        }
        return value;
    }

    private static int level(LocalPlayer player, ItemStack stack, ResourceKey<Enchantment> key) {
        if (stack.isEmpty()) return 0;
        return player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(key)
                .map(enchantment -> EnchantmentHelper.getItemEnchantmentLevel(enchantment, stack)).orElse(0);
    }

    @Override
    protected void onEnable() {
        wait = 0;
    }
}
