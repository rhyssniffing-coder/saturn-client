package dev.saturnclient.systems.modules.player;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.EnumMap;
import java.util.Map;

/** Warns when a piece of armor (or the held tool) gets low on durability, and once more when it is about to break. */
public final class ArmorAlertModule extends Module {
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST,
            EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};
    private static final int CHECK_TICKS = 10;
    /** Share of the durability left at which the second, urgent warning comes. */
    private static final float CRITICAL = 4;
    private final IntSetting percent = addSetting(new IntSetting("Percent", 15, 1, 50) {
        @Override
        protected String formatValue(int value) {
            return value + "%";
        }
    });
    private final BooleanSetting heldItem = addSetting(new BooleanSetting("Held item", true));
    private final BooleanSetting onScreen = addSetting(new BooleanSetting("Show on screen", true));
    private final BooleanSetting chat = addSetting(new BooleanSetting("Show in chat", false));
    private final BooleanSetting sound = addSetting(new BooleanSetting("Sound", true));
    private final Map<EquipmentSlot, Warning> warned = new EnumMap<>(EquipmentSlot.class);
    private int cooldown;

    private record Warning(net.minecraft.world.item.Item item, int level) {
    }

    public ArmorAlertModule() {
        super("Armor Alert", "Warns when armor, your shield or your held tool is close to breaking.", Category.PLAYER);
        percent.labelled("Warn below");
    }

    @Override
    protected void onEnable() {
        warned.clear();
        cooldown = 0;
    }

    @Override
    public void tick(Minecraft client) {
        var player = client.player;
        if (player == null || --cooldown > 0) return;
        cooldown = CHECK_TICKS;
        for (EquipmentSlot slot : SLOTS) {
            boolean hand = slot == EquipmentSlot.MAINHAND || slot == EquipmentSlot.OFFHAND;
            ItemStack stack = player.getItemBySlot(slot);
            if (hand && !heldItem.get() || stack.isEmpty() || !stack.isDamageableItem()) {
                // Switching to another item and back is not a new warning.
                if (!hand) warned.remove(slot);
                continue;
            }
            int left = stack.getMaxDamage() - stack.getDamageValue();
            float share = left * 100f / stack.getMaxDamage();
            int level = share > percent.get() ? 0 : share > CRITICAL ? 1 : 2;
            var before = warned.get(slot);
            if (level == 0) {
                if (before != null && before.item() == stack.getItem()) warned.remove(slot);
                continue;
            }
            if (before != null && before.item() == stack.getItem() && before.level() >= level) continue;
            warned.put(slot, new Warning(stack.getItem(), level));
            warn(client, stack, left, level);
        }
    }

    private void warn(Minecraft client, ItemStack stack, int left, int level) {
        String uses = left == 1 ? "1 use" : left + " uses";
        var text = Component.literal(stack.getHoverName().getString()
                + (level == 2 ? " is about to break: " : " is low: ") + uses + " left")
                .withStyle(level == 2 ? ChatFormatting.RED : ChatFormatting.GOLD);
        if (onScreen.get()) client.gui.hud.setOverlayMessage(text, false);
        if (chat.get()) client.player.sendSystemMessage(text);
        if (sound.get()) client.player.playSound(SoundEvents.ANVIL_LAND, 0.4f, level == 2 ? 1.1f : 1.6f);
    }
}
