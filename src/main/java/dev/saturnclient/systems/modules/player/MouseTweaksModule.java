package dev.saturnclient.systems.modules.player;

import dev.saturnclient.mixin.AbstractContainerScreenInvoker;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Inventory helpers: scroll to move items one by one, or hold Shift and drag to quick-move slots. */
public final class MouseTweaksModule extends Module {
    private static final int LEFT = 0;
    private static final int RIGHT = 1;
    private final BooleanSetting wheelTransfer = addSetting(new BooleanSetting("Wheel transfer", true));
    private final BooleanSetting reverse = addSetting(new BooleanSetting("Reverse scrolling", false));
    private final BooleanSetting dragTransfer = addSetting(new BooleanSetting("Drag transfer", true));
    private Slot lastDragSlot;
    private boolean registered;

    public MouseTweaksModule() {
        super("Mouse Tweaks", "Scroll down on an item to send one across, up to bring one back, with Shift for the whole stack. Hold Shift and drag to quick-move everything you pass.", Category.PLAYER);
        reverse.visibleWhen(wheelTransfer::get);
    }

    @Override
    protected void onEnable() {
        if (registered) {
            return;
        }
        registered = true;
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            // The creative menu fills its slots by its own rules.
            if (!(screen instanceof AbstractContainerScreen<?> container) || screen instanceof CreativeModeInventoryScreen) {
                return;
            }
            ScreenMouseEvents.afterMouseScroll(screen).register((scr, mouseX, mouseY, horizontal, vertical, consumed) -> {
                // The handler fires whether or not the module is enabled, so gate here.
                if (isEnabled() && wheelTransfer.get() && vertical != 0
                        && container.getMenu().getCarried().isEmpty()) {
                    scroll(client, container, hoveredSlot(container, mouseX, mouseY), vertical < 0 != reverse.get());
                }
                return false;
            });
        });
    }

    private static void scroll(Minecraft client, AbstractContainerScreen<?> screen, Slot slot, boolean push) {
        // Scrolling over a bundle picks an item inside it.
        if (slot == null || !slot.hasItem() || slot.getItem().has(DataComponents.BUNDLE_CONTENTS)) return;
        boolean result = !slot.mayPlace(slot.getItem());
        if (push && (client.hasShiftDown() || result)) {
            quickMove(screen, slot);
            return;
        }
        int side = side(screen, slot);
        if (side == 0 || result) return;
        if (push) {
            Slot goal = room(screen, slot, 3 - side);
            if (goal != null) moveOne(client, screen, slot, goal);
            return;
        }
        Slot source = same(screen, slot, 3 - side);
        if (source == null) return;
        if (client.hasShiftDown()) quickMove(screen, source);
        else if (slot.getItem().getCount() < slot.getMaxStackSize(slot.getItem())) moveOne(client, screen, source, slot);
    }

    /** 1 and 2 are the two halves items travel between; 0 is armor, crafting and the offhand in your own inventory. */
    private static int side(AbstractContainerScreen<?> screen, Slot slot) {
        var player = Minecraft.getInstance().player;
        boolean own = screen.getMenu() == player.inventoryMenu;
        if (slot.container != player.getInventory()) return own ? 0 : 2;
        int index = slot.getContainerSlot();
        if (index >= Inventory.INVENTORY_SIZE) return 0;
        return own && index >= Inventory.getSelectionSize() ? 2 : 1;
    }

    /** Where one more of this item fits: onto a stack of it first, else into an empty slot. */
    private static Slot room(AbstractContainerScreen<?> screen, Slot from, int side) {
        ItemStack stack = from.getItem();
        Slot empty = null;
        for (Slot slot : screen.getMenu().slots) {
            if (side(screen, slot) != side || !slot.isActive() || !slot.mayPlace(stack)) continue;
            if (!slot.hasItem()) {
                if (empty == null) empty = slot;
            } else if (ItemStack.isSameItemSameComponents(slot.getItem(), stack)
                    && slot.getItem().getCount() < slot.getMaxStackSize(stack)) {
                return slot;
            }
        }
        return empty;
    }

    private static Slot same(AbstractContainerScreen<?> screen, Slot like, int side) {
        for (Slot slot : screen.getMenu().slots) {
            if (side(screen, slot) == side && slot.isActive() && slot.hasItem() && slot.mayPlace(slot.getItem())
                    && slot.mayPickup(Minecraft.getInstance().player)
                    && ItemStack.isSameItemSameComponents(slot.getItem(), like.getItem())) return slot;
        }
        return null;
    }

    /** The clicks you would make by hand: pick the stack up, right-click one off, put the rest back. */
    private static void moveOne(Minecraft client, AbstractContainerScreen<?> screen, Slot from, Slot to) {
        if (client.gameMode == null || !from.mayPickup(client.player)) return;
        click(client, screen, from, LEFT, ContainerInput.PICKUP);
        click(client, screen, to, RIGHT, ContainerInput.PICKUP);
        if (!screen.getMenu().getCarried().isEmpty()) click(client, screen, from, LEFT, ContainerInput.PICKUP);
    }

    @Override
    public void tick(Minecraft client) {
        if (!dragTransfer.get() || client.player == null
                || !(client.gui.screen() instanceof AbstractContainerScreen<?> container)
                || container instanceof CreativeModeInventoryScreen) {
            lastDragSlot = null;
            return;
        }
        if (!client.mouseHandler.isLeftPressed() || !client.hasShiftDown() || !container.getMenu().getCarried().isEmpty()) {
            lastDragSlot = null;
            return;
        }
        Slot slot = hoveredSlot(container,
                client.mouseHandler.xpos() / client.getWindow().getGuiScale(),
                client.mouseHandler.ypos() / client.getWindow().getGuiScale());
        if (slot == null || slot == lastDragSlot) {
            return;
        }
        // The game itself already moves the slot the drag starts on.
        boolean first = lastDragSlot == null;
        lastDragSlot = slot;
        if (!first) quickMove(container, slot);
    }

    @Override
    protected void onDisable() {
        lastDragSlot = null;
    }

    /** Vanilla's hovered slot; reflection by mapped name would fail at runtime, so use the accessor. */
    private static Slot hoveredSlot(AbstractContainerScreen<?> screen, double mouseX, double mouseY) {
        return ((AbstractContainerScreenInvoker) screen).saturn$getHoveredSlot(mouseX, mouseY);
    }

    private static void quickMove(AbstractContainerScreen<?> screen, Slot slot) {
        var client = Minecraft.getInstance();
        if (slot == null || !slot.hasItem() || client.gameMode == null) {
            return;
        }
        click(client, screen, slot, LEFT, ContainerInput.QUICK_MOVE);
    }

    private static void click(Minecraft client, AbstractContainerScreen<?> screen, Slot slot, int button, ContainerInput input) {
        // handleContainerInput wants the menu slot id (slot.index), not the
        // index inside the underlying container.
        client.gameMode.handleContainerInput(screen.getMenu().containerId, slot.index, button, input, client.player);
    }
}
