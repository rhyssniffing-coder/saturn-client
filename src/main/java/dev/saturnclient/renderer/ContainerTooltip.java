package dev.saturnclient.renderer;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** The slots of a shulker box drawn inside its tooltip. */
public record ContainerTooltip(List<ItemStack> slots) implements TooltipComponent, ClientTooltipComponent {
    private static final int COLUMNS = 9;
    private static final int SLOT = 18;
    private static final int GAP = 4;

    private int rows() {
        return Math.max(1, (slots.size() + COLUMNS - 1) / COLUMNS);
    }

    @Override
    public int getHeight(Font font) {
        return rows() * SLOT + GAP * 2;
    }

    @Override
    public int getWidth(Font font) {
        return COLUMNS * SLOT;
    }

    @Override
    public void extractImage(Font font, int x, int y, int width, int height, GuiGraphicsExtractor graphics) {
        int top = y + GAP / 2;
        for (int slot = 0; slot < rows() * COLUMNS; slot++) {
            int left = x + slot % COLUMNS * SLOT;
            int row = top + slot / COLUMNS * SLOT;
            graphics.fill(left, row, left + SLOT - 1, row + SLOT - 1, 0x30FFFFFF);
            ItemStack stack = slot < slots.size() ? slots.get(slot) : ItemStack.EMPTY;
            if (stack.isEmpty()) continue;
            graphics.item(stack, left + 1, row + 1, slot);
            graphics.itemDecorations(font, stack, left + 1, row + 1);
        }
    }
}
