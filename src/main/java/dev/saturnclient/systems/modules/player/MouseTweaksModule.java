package dev.saturnclient.systems.modules.player;

import dev.saturnclient.mixin.AbstractContainerScreenInvoker;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.settings.BooleanSetting;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;

/** Inventory helpers: scroll to quick-move a slot, or drag to mass quick-move. */
public final class MouseTweaksModule extends Module {
    private final BooleanSetting wheelTransfer = addSetting(new BooleanSetting("Wheel transfer", true));
    private final BooleanSetting dragTransfer = addSetting(new BooleanSetting("Drag transfer", true));
    private Slot lastDragSlot;
    private boolean registered;

    public MouseTweaksModule() {
        super("Mouse Tweaks", "Scroll over a slot to quick-move it, or drag with an empty cursor.", Category.PLAYER);
    }

    @Override
    protected void onEnable() {
        if (registered) {
            return;
        }
        registered = true;
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?> container)) {
                return;
            }
            ScreenMouseEvents.afterMouseScroll(screen).register((scr, mouseX, mouseY, horizontal, vertical, consumed) -> {
                // The handler fires whether or not the module is enabled, so gate here.
                if (isEnabled() && wheelTransfer.get() && vertical != 0
                        && container.getMenu().getCarried().isEmpty()) {
                    quickMove(container, hoveredSlot(container, mouseX, mouseY));
                }
                return false;
            });
        });
    }

    @Override
    public void tick(Minecraft client) {
        if (!dragTransfer.get() || client.player == null
                || !(client.gui.screen() instanceof AbstractContainerScreen<?> container)) {
            lastDragSlot = null;
            return;
        }
        boolean leftDown = client.mouseHandler.isLeftPressed();
        if (!leftDown || !container.getMenu().getCarried().isEmpty()) {
            lastDragSlot = null;
            return;
        }
        Slot slot = hoveredSlot(container,
                client.mouseHandler.xpos() / client.getWindow().getGuiScale(),
                client.mouseHandler.ypos() / client.getWindow().getGuiScale());
        if (slot == null || slot == lastDragSlot) {
            return;
        }
        lastDragSlot = slot;
        quickMove(container, slot);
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
        if (slot == null || !slot.hasItem() || Minecraft.getInstance().gameMode == null) {
            return;
        }
        // handleContainerInput wants the menu slot id (slot.index), not the
        // index inside the underlying container.
        Minecraft.getInstance().gameMode.handleContainerInput(
                screen.getMenu().containerId, slot.index, 0, ContainerInput.QUICK_MOVE, Minecraft.getInstance().player);
    }
}
