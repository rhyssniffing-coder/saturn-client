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
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.utils.render.Win32Overlay;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.player.Player;


import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;

public final class StreamProofModule extends Module {
    private static final String SATURN_ONLY = "Saturn only";
    private static final String ALL_VISUALS = "All client visuals";
    private static final String PANIC_KEY = "Panic key";

    private final ModeSetting mode = addSetting(new ModeSetting("Mode", SATURN_ONLY, SATURN_ONLY, ALL_VISUALS));
    private final BooleanSetting hideHud = addSetting(new BooleanSetting("Hide HUD", true));
    private final BooleanSetting hideEsp = addSetting(new BooleanSetting("Hide ESP", true));
    private final BooleanSetting hideNotifications = addSetting(new BooleanSetting("Hide Notifications", true));
    private final BooleanSetting overlayWindow = addSetting(new BooleanSetting("Overlay window", false));
    private final BooleanSetting overlayNames = addSetting(new BooleanSetting("Overlay names", true));
    private final BindSetting panicKey = addSetting(new PanicKeySetting());

    private boolean panicHeld;
    private Win32Overlay overlay;
    private volatile List<Box> overlayBoxes = List.of();

    private record Box(int x1, int y1, int x2, int y2, String name) {
    }

    public StreamProofModule() {
        super("Stream Proof", "Hides HUD, ESP and notifications on demand for clean streams. The ClickGUI is never closed or hidden.", Category.CLIENT);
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
        }
        panicHeld = down;
        updateOverlayWindow(event.client());
    }

    // ------------------------------------------------------------------ overlay window

    /**
     * External overlay: a native topmost window over the game, excluded from
     * captures via WDA_EXCLUDEFROMCAPTURE. ESP-style boxes are drawn there with
     * GDI, so they show on the monitor but never in the stream feed.
     */
    private void updateOverlayWindow(Minecraft client) {
        boolean wanted = isEnabled() && overlayWindow.get() && client.player != null
                && client.level != null && Win32Overlay.available();
        if (!wanted) {
            if (overlay != null) {
                overlay.destroy();
                overlay = null;
                overlayBoxes = List.of();
            }
            return;
        }
        long hwnd = Win32Overlay.findGameWindow();
        if (hwnd == 0) return;
        if (overlay == null) {
            overlay = Win32Overlay.create(hwnd, StreamProofModule.this::paintOverlay);
            if (overlay == null) return;
        }
        overlay.position(hwnd);
        computeOverlayBoxes(client);
        overlay.repaint();
    }

    private void computeOverlayBoxes(Minecraft client) {
        List<Box> result = new ArrayList<>();
        int accent = SaturnClient.MODULES.get(ClickGuiModule.class).accentColor() & 0x00FFFFFF;
        for (Player player : client.level.players()) {
            if (player == client.player || player.isSpectator() || !player.isAlive()) continue;
            if (SaturnClient.FRIENDS.isFriend(player)) continue;
            if (client.player.distanceToSqr(player) > 64 * 64) continue;
            var feet = client.gameRenderer.projectPointToScreen(player.position());
            var head = client.gameRenderer.projectPointToScreen(
                    player.position().add(0, player.getBbHeight() * 1.05, 0));
            if (feet == null || head == null) continue;
            float height = Math.abs((float) (feet.y - head.y));
            if (height < 4) continue;
            float pad = height * 0.22f;
            int x1 = (int) (Math.min(feet.x, head.x) - pad);
            int x2 = (int) (Math.max(feet.x, head.x) + pad);
            int y1 = (int) Math.min(feet.y, head.y);
            int y2 = (int) Math.max(feet.y, head.y);
            result.add(new Box(x1, y1, x2, y2, overlayNames.get() ? player.getScoreboardName() : null));
        }
        overlayBoxes = result;
    }

    private void paintOverlay(MemorySegment hdc, Win32Overlay.Gdi gdi, int width, int height) {
        int accent = SaturnClient.MODULES.get(ClickGuiModule.class).accentColor() & 0x00FFFFFF;
        for (Box box : overlayBoxes) {
            gdi.box(hdc, box.x1(), box.y1(), box.x2(), box.y2(), accent, 2);
            if (box.name() != null) {
                gdi.text(hdc, box.name(), box.x1(), Math.max(0, box.y1() - 14), 0xFFFFFF);
            }
        }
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

    public static boolean hideNotifications() {
        StreamProofModule module = module();
        return module != null && module.isEnabled() && module.hideNotifications.get();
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
