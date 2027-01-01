package dev.saturnclient.utils.combat;

import java.util.function.ToDoubleFunction;
import java.util.function.Predicate;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class MeleeWeapons {
    private MeleeWeapons() {
    }

    /** The hotbar axe that hits hardest and is not about to break, or -1. */
    public static int bestAxe(Inventory inventory) {
        return best(inventory, stack -> stack.is(ItemTags.AXES), stack -> damage(stack)
                + 0.5 * level(inventory.player, stack, Enchantments.SHARPNESS));
    }

    /** The hotbar mace that does most to {@code target} from the height you have fallen, or -1. */
    public static int bestMace(Player player, LivingEntity target) {
        double fall = Math.max(0, player.fallDistance);
        double smash = fall <= 1.5 ? 0 : Math.min(fall, 3) * 4 + Math.clamp(fall - 3, 0, 5) * 2 + Math.max(0, fall - 8);
        float armor = target == null ? 20 : target.getArmorValue();
        float toughness = target == null ? 12 : (float) target.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        return best(player.getInventory(), stack -> stack.is(Items.MACE), stack -> {
            double density = smash == 0 ? 0 : 0.5 * level(player, stack, Enchantments.DENSITY) * fall;
            return MeleeDamageEstimate.reduce((float) (damage(stack) + smash + density), armor, toughness, 0, 0, 0,
                    level(player, stack, Enchantments.BREACH));
        });
    }

    private static int best(Inventory inventory, Predicate<ItemStack> matches, ToDoubleFunction<ItemStack> score) {
        int best = -1;
        double most = Double.NEGATIVE_INFINITY;
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (!matches.test(stack)) continue;
            double value = score.applyAsDouble(stack);
            // One use left: only when there is nothing else.
            if (stack.isDamageableItem() && stack.getMaxDamage() - stack.getDamageValue() <= 1) value -= 1000;
            if (value > most + 1.0e-6) {
                most = value;
                best = slot;
            }
        }
        return best;
    }

    private static double damage(ItemStack stack) {
        double[] sum = {1};
        stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).forEach(EquipmentSlot.MAINHAND,
                (attribute, modifier) -> {
                    if (attribute.is(Attributes.ATTACK_DAMAGE)) sum[0] += modifier.amount();
                });
        return sum[0];
    }

    private static int level(Player player, ItemStack stack, ResourceKey<Enchantment> key) {
        return player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(key)
                .map(enchantment -> EnchantmentHelper.getItemEnchantmentLevel(enchantment, stack)).orElse(0);
    }

    public static boolean isWeapon(ItemStack stack) {
        return stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES) || stack.is(ItemTags.SPEARS)
                || stack.is(Items.MACE) || stack.is(Items.TRIDENT);
    }
}
