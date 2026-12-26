package dev.saturnclient.systems.modules.player;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.MillisecondsSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.hud.HudPlacement;
import dev.saturnclient.utils.rotation.RotationRaycast;
import dev.saturnclient.utils.world.BlockPlacement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.Locale;

public final class FastPlaceModule extends Module {
    private static final int TRACE_POINTS = 24;

    private final IntSetting delay = addSetting(new IntSetting("Delay", 1, 1, 3) {
        @Override
        protected String formatValue(int value) {
            return value == 1 ? "1 tick" : value + " ticks";
        }
    });
    private final BooleanSetting blocksOnly = addSetting(new BooleanSetting("Blocks only", true));
    private final BooleanSetting fullWorldRaycast = addSetting(new BooleanSetting("Full-world raycast", true));
    private final BooleanSetting debugTrace = addSetting(new BooleanSetting("Debug trace", false));
    private final MillisecondsSetting traceDuration = addSetting(new MillisecondsSetting("Trace duration", 500, 100, 2000));

    private Trace trace;

    public FastPlaceModule() {
        super("Fast Place", "Shortens the delay between placing blocks.",
                Category.PLAYER);
    }

    public int delay(LocalPlayer player, int vanilla) {
        if (!isEnabled() || player == null) return vanilla;
        if (blocksOnly.get() && !holdingBlock(player)) return vanilla;
        if (fullWorldRaycast.get() && !validateRaycast(player)) return vanilla;
        return Math.min(vanilla, delay.get());
    }

    private boolean validateRaycast(LocalPlayer player) {
        var client = Minecraft.getInstance();
        if (client.level == null || !(client.hitResult instanceof BlockHitResult expected)
                || expected.getType() != HitResult.Type.BLOCK) {
            return true;
        }
        float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        var rotation = RotationRaycast.interactionRotation(client, partialTick);
        var eyes = player.getEyePosition(partialTick);
        var hit = BlockPlacement.trace(client, eyes, rotation.direction());
        boolean valid = hit != null && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(expected.getBlockPos()) && hit.getDirection() == expected.getDirection();
        if (debugTrace.get()) {
            trace = new Trace(eyes, expected.getLocation(), expected.getBlockPos(), valid, System.nanoTime());
        }
        return valid;
    }

    private static boolean holdingBlock(LocalPlayer player) {
        for (var hand : InteractionHand.values()) {
            if (player.getItemInHand(hand).getItem() instanceof BlockItem) return true;
        }
        return false;
    }

    @Override
    protected void onDisable() {
        trace = null;
    }

    private void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!isEnabled() || !debugTrace.get() || trace == null || client.player == null || client.level == null
                || client.gui.hud.isHidden()) {
            return;
        }
        long age = (System.nanoTime() - trace.time()) / 1_000_000L;
        if (age >= traceDuration.get()) {
            trace = null;
            return;
        }
        var camera = client.gameRenderer.mainCamera();
        if (camera.isPanoramicMode()) return;
        float scale = HudPlacement.scale(client);
        float viewportWidth = graphics.guiWidth() / scale;
        float viewportHeight = graphics.guiHeight() / scale;
        var matrix = camera.getViewRotationProjectionMatrix(new Matrix4f());
        int color = trace.valid() ? 0xFF66F29A : 0xFFFF6B6B;
        var pose = graphics.pose();
        pose.pushMatrix();
        try {
            pose.scale(scale);
            for (int index = 0; index <= TRACE_POINTS; index++) {
                var point = trace.from().lerp(trace.to(), (float) index / TRACE_POINTS);
                var projected = project(matrix, point.subtract(camera.position()), viewportWidth, viewportHeight);
                if (projected == null) continue;
                int x = (int) projected.x;
                int y = (int) projected.y;
                graphics.fill(x - 1, y - 1, x + 2, y + 2, color);
            }
            var label = String.format(Locale.ROOT, "FastPlace %s %d, %d, %d",
                    trace.valid() ? "OK" : "BLOCKED", trace.block().getX(), trace.block().getY(), trace.block().getZ());
            graphics.text(client.font, label, 6, 6, color, true);
        } finally {
            pose.popMatrix();
        }
    }

    private static Vector4f project(Matrix4f matrix, Vec3 relative, float width, float height) {
        var projected = matrix.transform(new Vector4f((float) relative.x, (float) relative.y, (float) relative.z, 1));
        if (!projected.isFinite() || projected.w <= 0.001f || projected.z < -projected.w || projected.z > projected.w) {
            return null;
        }
        float x = (projected.x / projected.w + 1) * width / 2;
        float y = (1 - projected.y / projected.w) * height / 2;
        if (x < 0 || x > width || y < 0 || y > height) return null;
        return projected.set(x, y, 0, 1);
    }

    @EventHandler(priority = 40)
    private void onOverlayRender(OverlayRenderEvent event) {
        render(event.client(), event.graphics());
    }

    private record Trace(Vec3 from, Vec3 to, BlockPos block, boolean valid, long time) {
    }
}
