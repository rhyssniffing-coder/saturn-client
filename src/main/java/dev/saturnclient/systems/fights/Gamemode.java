package dev.saturnclient.systems.fights;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.bots.PvpBotModule;
import dev.saturnclient.systems.modules.Module;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Which gamemode a fight belongs to. A running bot tells by its name, otherwise the kit does. */
final class Gamemode {
    private static final int POT_KIT = 5;

    private Gamemode() {
    }

    static String of(LocalPlayer player) {
        for (Module module : SaturnClient.MODULES.modules()) {
            if (module instanceof PvpBotModule && module.isEnabled()) return module.name().replaceAll(" Bot$", "");
        }
        List<ItemStack> kit = new ArrayList<>(player.getInventory().getNonEquipmentItems());
        for (EquipmentSlot slot : EquipmentSlot.values()) if (slot != EquipmentSlot.MAINHAND) kit.add(player.getItemBySlot(slot));
        if (has(kit, Items.END_CRYSTAL) && has(kit, Items.OBSIDIAN) || has(kit, Items.RESPAWN_ANCHOR) && has(kit, Items.GLOWSTONE)) return "Crystal";
        if (has(kit, Items.TNT_MINECART)) return "Cart";
        if (has(kit, Items.MACE)) {
            if (has(kit, stack -> stack.has(DataComponents.KINETIC_WEAPON))) return "Spear Mace";
            if (!has(kit, Items.ELYTRA)) return "Mace";
            return has(kit, Items.FIREWORK_ROCKET) ? "Rocket Mace" : "Elytra Mace";
        }
        // SMP kits hold healing pots too, but next to totems, shields or webs.
        boolean survival = has(kit, Items.TOTEM_OF_UNDYING) || has(kit, Items.SHIELD) || has(kit, Items.COBWEB);
        if (!survival && kit.stream().filter(Gamemode::healing).count() >= POT_KIT) return "Pot";
        if (has(kit, Items.COBWEB) && player.getItemBySlot(EquipmentSlot.CHEST).is(Items.DIAMOND_CHESTPLATE)) return "Diamond SMP";
        if (has(kit, Items.ENDER_PEARL)) return "SMP";
        if (has(kit, Items.LAVA_BUCKET) && has(kit, Items.GOLDEN_APPLE)) return "UHC";
        if (has(kit, Items.SHIELD) && has(kit, stack -> stack.is(ItemTags.AXES))) return "Axe";
        return has(kit, stack -> stack.is(ItemTags.SWORDS)) ? "Sword" : "Other";
    }

    private static boolean healing(ItemStack stack) {
        if (!stack.is(Items.SPLASH_POTION)) return false;
        var contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents == null) return false;
        for (var effect : contents.getAllEffects()) if (effect.is(MobEffects.INSTANT_HEALTH)) return true;
        return false;
    }

    private static boolean has(List<ItemStack> kit, Item item) {
        return has(kit, stack -> stack.is(item));
    }

    private static boolean has(List<ItemStack> kit, Predicate<ItemStack> wanted) {
        return kit.stream().anyMatch(wanted);
    }
}
