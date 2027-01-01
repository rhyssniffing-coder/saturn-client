package dev.saturnclient.systems.modules.movement;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.InputEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.entity.player.Input;

public final class InventoryWalkModule extends Module {
    private final BooleanSetting jump = addSetting(new BooleanSetting("Jump", true));
    private final BooleanSetting sneak = addSetting(new BooleanSetting("Sneak", false));

    public InventoryWalkModule() {
        super("Inventory Walk", "Lets you keep walking while your inventory or a chest is open. Some servers do not allow this.", Category.MOVEMENT);
    }

    @EventHandler(priority = 40)
    private void onInput(InputEvent event) {
        var client = event.client();
        Screen screen = client.gui.screen();
        if (!(screen instanceof AbstractContainerScreen<?>) || types(screen) || !client.getWindow().isFocused()) return;
        var options = client.options;
        event.input(new Input(held(options.keyUp), held(options.keyDown), held(options.keyLeft), held(options.keyRight),
                jump.get() && held(options.keyJump), sneak.get() && held(options.keyShift), held(options.keySprint) || event.input().sprint()));
    }

    /** Letters belong to the text field then, such as an anvil's name or the search of a recipe book. */
    private static boolean types(Screen screen) {
        return screen instanceof CreativeModeInventoryScreen
                || screen.children().stream().anyMatch(child -> child instanceof EditBox box && box.isFocused());
    }

    private static boolean held(KeyMapping mapping) {
        var key = KeyMappingHelper.getBoundKeyOf(mapping);
        return key.getType() != InputConstants.Type.MOUSE && !key.equals(InputConstants.UNKNOWN) && InputConstants.isKeyDown(key.getValue());
    }
}
