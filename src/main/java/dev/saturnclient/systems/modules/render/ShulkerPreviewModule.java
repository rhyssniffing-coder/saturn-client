package dev.saturnclient.systems.modules.render;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.renderer.ContainerTooltip;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Hovering a shulker box (or any item holding a container) shows what is inside
 * without opening it.
 */
public final class ShulkerPreviewModule extends Module {
    private final ModeSetting show = addSetting(new ModeSetting("Show as", "Pictures", "Pictures", "List"));
    private final IntSetting maxLines = addSetting(new IntSetting("Max lines", 9, 1, 27));
    private final BooleanSetting showCounts = addSetting(new BooleanSetting("Show counts", true));

    public ShulkerPreviewModule() {
        super("Shulker Preview", "Shows what is inside a shulker box when you hover over it.", Category.RENDER);
        maxLines.visibleWhen(() -> !pictures());
        showCounts.visibleWhen(() -> !pictures());
    }

    private boolean pictures() {
        return show.get().equals("Pictures");
    }

    /** Called from ItemStackTooltipMixin: the slots as they lie in the box, or null. */
    public ContainerTooltip picture(ItemStack stack) {
        if (!isEnabled() || !pictures()) return null;
        var contents = stack.get(DataComponents.CONTAINER);
        if (contents == null) return null;
        var slots = contents.itemCopies().toList();
        return slots.stream().allMatch(ItemStack::isEmpty) ? null : new ContainerTooltip(slots);
    }

    /** Called from the tooltip mixin; appends the container contents to the tooltip. */
    public void appendPreview(ItemStack stack, List<Component> tooltip) {
        if (!isEnabled() || pictures() || tooltip.isEmpty()) return;
        var contents = stack.get(DataComponents.CONTAINER);
        if (contents == null) return;
        var items = contents.nonEmptyItemCopyStream().toList();
        if (items.isEmpty()) return;
        tooltip.add(Component.empty());
        tooltip.add(Component.literal("Contents").withStyle(ChatFormatting.DARK_GRAY));
        int shown = 0;
        for (ItemStack item : items) {
            if (shown >= maxLines.get()) {
                tooltip.add(Component.literal("+" + (items.size() - shown) + " more")
                        .withStyle(ChatFormatting.DARK_GRAY));
                break;
            }
            String name = item.getHoverName().getString();
            String line = showCounts.get() && item.getCount() > 1
                    ? item.getCount() + "\u00d7 " + name : name;
            tooltip.add(Component.literal("\u25aa " + line).withStyle(ChatFormatting.GRAY));
            shown++;
        }
    }
}
