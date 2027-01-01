package dev.saturnclient.systems.modules.render;

import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

public final class ArmorHudModule extends ItemTilesHud {
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private final ModeSetting numbers = addSetting(new ModeSetting("Show", "Percent", "Percent", "Hits left"));
    private final BooleanSetting hands = addSetting(new BooleanSetting("Hands", true));
    private final BooleanSetting totems = addSetting(new BooleanSetting("Totem count", true));
    private final IntSetting warning = addSetting(new IntSetting("Red below", 20, 0, 100) {
        @Override
        protected String formatValue(int value) {
            return value + "%";
        }
    });

    public ArmorHudModule() {
        super("Armor HUD", "Shows your armor, the items in your hands and how much they can still take.", "NO  ARMOR", 1, 0.9f);
    }

    @Override
    List<Tile> tiles(Minecraft client) {
        var player = client.player;
        var tiles = new ArrayList<Tile>();
        for (EquipmentSlot slot : ARMOR) add(tiles, player.getItemBySlot(slot));
        if (hands.get()) {
            add(tiles, player.getMainHandItem());
            add(tiles, player.getOffhandItem());
        }
        if (totems.get()) {
            int count = 0;
            ItemStack totem = ItemStack.EMPTY;
            var inventory = player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                ItemStack stack = inventory.getItem(i);
                if (!stack.is(Items.TOTEM_OF_UNDYING)) continue;
                count += stack.getCount();
                totem = stack;
            }
            if (count > 0) tiles.add(new Tile(totem, "x" + count, 0, HudStyle.accent(), false));
        }
        return tiles;
    }

    private void add(List<Tile> tiles, ItemStack stack) {
        if (!stack.isDamageableItem()) return;
        int left = stack.getMaxDamage() - stack.getDamageValue();
        float share = left / (float) stack.getMaxDamage();
        boolean low = share * 100 < warning.get();
        String text = numbers.get().equals("Percent") ? Math.max(1, Math.round(share * 100)) + "%" : Integer.toString(left);
        tiles.add(new Tile(stack, text, share, low ? SaturnStyle.danger() : HudStyle.readable(stack.getBarColor() | 0xFF000000), low));
    }
}
