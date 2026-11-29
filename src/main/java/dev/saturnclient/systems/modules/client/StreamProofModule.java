package dev.saturnclient.systems.modules.client;

import com.mojang.blaze3d.platform.InputConstants;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

public final class StreamProofModule extends Module {
    private static final String SATURN_ONLY = "Saturn only";
    private static final String ALL_VISUALS = "All client visuals";
    private static final String PANIC_KEY = "Panic key";

    private static volatile Runnable closeGuiHandler = () -> { };

    private final ModeSetting mode = addSetting(new ModeSetting("Mode", SATURN_ONLY, SATURN_ONLY, ALL_VISUALS));
    private final BooleanSetting hideHud = addSetting(new BooleanSetting("Hide HUD", true));
    private final BooleanSetting hideEsp = addSetting(new BooleanSetting("Hide ESP", true));
    private final BooleanSetting hideGui = addSetting(new BooleanSetting("Hide ClickGUI", true));
    private final BooleanSetting hideNotifications = addSetting(new BooleanSetting("Hide Notifications", true));
    private final BooleanSetting closeGuiOnPanic = addSetting(new BooleanSetting("Close GUI on panic", true));
    private final BindSetting panicKey = addSetting(new PanicKeySetting());

    private boolean panicHeld;

    public StreamProofModule() {
        super("Stream Proof", "Hides client overlays on demand for clean streams.", Category.CLIENT);
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @Override
    protected void onEnable() {
        panicHeld = panicKey.isDown();
    }

    @Override
    protected void onDisable() {
        panicHeld = panicKey.isDown();
    }

    // Runs after ModuleManager's normal bind pass so a panic key shared with the
    // module bind always leaves the module enabled instead of toggling it off.
    @EventHandler(priority = 240)
    private void onTick(PreTickEvent event) {
        boolean down = panicKey.isDown();
        if (down && !panicHeld && canPanic(event.client())) {
            setEnabled(true);
            if (closeGuiOnPanic.get()) requestCloseGui();
        }
        panicHeld = down;
    }

    private boolean canPanic(Minecraft client) {
        if (!client.getWindow().isFocused()) {
            return false;
        }
        ClickGuiModule gui = SaturnClient.MODULES.get(ClickGuiModule.class);
        if (gui.isBinding() || gui.isTyping()) {
            return false;
        }
        Screen screen = client.gui.screen();
        return screen == null || !(screen.getFocused() instanceof EditBox);
    }

    private static StreamProofModule module() {
        for (Module module : SaturnClient.MODULES.modules()) {
            if (module instanceof StreamProofModule streamProof) {
                return streamProof;
            }
        }
        return null;
    }

    public static boolean active() {
        StreamProofModule module = module();
        return module != null && module.isEnabled();
    }

    /** Use this alongside {@link #hideHud()} for vanilla or third-party HUDs. */
    public static boolean allVisuals() {
        StreamProofModule module = module();
        return module != null && module.isEnabled() && ALL_VISUALS.equals(module.mode.get());
    }

    public static boolean hideHud() {
        StreamProofModule module = module();
        return module != null && module.isEnabled() && module.hideHud.get();
    }

    public static boolean hideEsp() {
        StreamProofModule module = module();
        return module != null && module.isEnabled() && module.hideEsp.get();
    }

    public static boolean hideGui() {
        StreamProofModule module = module();
        return module != null && module.isEnabled() && module.hideGui.get();
    }

    public static boolean hideNotifications() {
        StreamProofModule module = module();
        return module != null && module.isEnabled() && module.hideNotifications.get();
    }

    /** Installed by GUI code; the module itself does not modify ClickGuiModule. */
    public static void setCloseGuiHandler(Runnable handler) {
        closeGuiHandler = handler == null ? () -> { } : handler;
    }

    public static void requestCloseGui() {
        closeGuiHandler.run();
    }

    private static final class PanicKeySetting extends BindSetting {
        private PanicKeySetting() {
            defaultTo(InputConstants.KEY_P);
            bind(InputConstants.KEY_P);
        }

        @Override
        public String name() {
            return PANIC_KEY;
        }
    }
}
