package dev.saturnclient.systems.modules.movement;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * Keeps vanilla's edge clip active while walking. The exact same guard the game
 * runs when you sneak (maybeBackOffFromEdge) back-offs the movement before an
 * edge, without the sneak pose or the sneak slowdown, and stays fully consistent
 * with the server because vanilla computes the clamp itself.
 */
public final class SafeWalkModule extends Module {
    private final BooleanSetting releaseOnForward = addSetting(new BooleanSetting("Release On Forward", false));

    public SafeWalkModule() {
        super("Safe Walk", "Stops the player at block edges with vanilla's sneak edge clip.", Category.MOVEMENT);
    }

    /** Called from PlayerEdgeClipMixin while vanilla decides whether to clip at the ledge. */
    public static boolean edgeClipRequested() {
        SafeWalkModule module = SaturnClient.MODULES.get(SafeWalkModule.class);
        if (module == null || !module.isEnabled()) return false;
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (player == null || client.level == null) return false;
        if (player.isShiftKeyDown() || !player.onGround()) return false;
        if (module.releaseOnForward.get() && client.options.keyUp.isDown()) return false;
        return true;
    }
}
