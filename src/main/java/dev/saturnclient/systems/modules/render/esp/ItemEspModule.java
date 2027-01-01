package dev.saturnclient.systems.modules.render.esp;

import dev.saturnclient.renderer.ThemeColors;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ModeSetting;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.Set;

/** Items lying on the ground. */
public final class ItemEspModule extends WorldEspModule {
    private static final int VALUABLE = 0xFFC94D;
    private static final Set<Item> PRIZES = Set.of(Items.TOTEM_OF_UNDYING, Items.ELYTRA, Items.MACE, Items.TRIDENT, Items.ENCHANTED_GOLDEN_APPLE,
            Items.GOLDEN_APPLE, Items.END_CRYSTAL, Items.ENCHANTED_BOOK, Items.NETHER_STAR, Items.BEACON, Items.HEAVY_CORE, Items.DIAMOND,
            Items.DIAMOND_BLOCK, Items.EMERALD_BLOCK, Items.ANCIENT_DEBRIS, Items.EXPERIENCE_BOTTLE, Items.ENDER_PEARL);

    private final ModeSetting show = addSetting(new ModeSetting("Show", "All items", "All items", "Valuable only"));
    private final BooleanSetting names = addSetting(new BooleanSetting("Names", true));

    public ItemEspModule() {
        super("Item ESP", "Shows dropped items through walls. Valuable ones are gold.");
        addShared(64, 128);
    }

    @Override
    protected void scan(Minecraft client, ClientLevel level) {
    }

    @Override
    protected List<Mark> marks(Minecraft client, ClientLevel level) {
        return List.of();
    }

    @Override
    protected void forget() {
    }

    @Override
    protected void moving(Minecraft client, float partialTick, List<Mark> marks) {
        boolean valuableOnly = show.get().equals("Valuable only");
        for (Entity entity : client.level.entitiesForRendering()) {
            if (!(entity instanceof ItemEntity item)) continue;
            ItemStack stack = item.getItem();
            boolean valuable = valuable(stack);
            if (valuableOnly && !valuable) continue;
            var box = entity.getBoundingBox().move(entity.getPosition(partialTick).subtract(entity.position()));
            String name = !names.get() ? null : stack.getHoverName().getString() + (stack.getCount() > 1 ? " x" + stack.getCount() : "");
            marks.add(new Mark(box, valuable ? VALUABLE : ThemeColors.primary(), name));
        }
    }

    private static boolean valuable(ItemStack stack) {
        if (stack.isEnchanted() || PRIZES.contains(stack.getItem())) return true;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return id.startsWith("netherite_") || id.startsWith("diamond_") || id.endsWith("shulker_box");
    }
}
