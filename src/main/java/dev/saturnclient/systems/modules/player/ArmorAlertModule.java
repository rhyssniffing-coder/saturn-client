package dev.saturnclient.systems.modules.player;

import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.HashSet;
import java.util.Set;

/** Warns once when a piece of armor (or the held tool) gets low on durability. */
public final class ArmorAlertModule extends Module {
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST,
            EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND};
    private final IntSetting percent = addSetting(new IntSetting("Percent", 15, 1, 50));
    private final BooleanSetting heldItem = addSetting(new BooleanSetting("Held item", true));
    private final Set<String> warned = new HashSet<>();
    private int cooldown;

    public ArmorAlertModule() {
        super("Armor Alert", "Warns when armor or your held tool is close to breaking.", Category.PLAYER);
    }

    @Override
    public void tick(Minecraft client) {
        if (client.player == null || --cooldown > 0) {
            return;
        }
        cooldown = 20;
        for (EquipmentSlot slot : SLOTS) {
            if (slot == EquipmentSlot.MAINHAND && !heldItem.get()) {
                continue;
            }
            ItemStack stack = slot == EquipmentSlot.MAINHAND
                    ? client.player.getMainHandItem() : client.player.getItemBySlot(slot);
            if (stack.isEmpty() || !stack.isDamageableItem()) {
                continue;
            }
            String key = slot.name() + stack.getItem();
            int left = stack.getMaxDamage() - stack.getDamageValue();
            if (left * 100f / stack.getMaxDamage() <= percent.get()) {
                if (warned.add(key)) {
                    client.player.sendSystemMessage(Component.literal(
                            "\u00a7c[Saturn]\u00a77 " + stack.getHoverName().getString()
                                    + " low: " + left + " uses left"));
                    if (client.level != null) {
                        client.player.playSound(net.minecraft.sounds.SoundEvents.ANVIL_LAND, 0.4f, 1.6f);
                    }
                }
            } else {
                warned.remove(key);
            }
        }
    }
}
