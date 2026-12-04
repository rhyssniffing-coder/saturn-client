package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.Targets;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * Beta debug overlay for reach and hitboxes.
 *
 * <p>Reach is a horizontal world-space circle around the local player projected
 * through the real camera matrix. Debug only; no bypass is claimed.</p>
 */
public final class CombatDebugModule extends Module {
    private static final int ACCENT = 0xFF62C7FF;
    private static final int MUTED = 0xFF9AA5B1;
    private static final int CIRCLE_SEGMENTS = 72;

    private final BooleanSetting showReach = addSetting(new BooleanSetting("Show reach", true));
    private final BooleanSetting showHitboxes = addSetting(new BooleanSetting("Show hitboxes", true));
    private final IntSetting reach = addSetting(new IntSetting("Reach", 3, 1, 6));

    public CombatDebugModule() {
        super("Combat Debug", "Beta debug overlay: projected reach circle and hitboxes; no bypass claimed.", Category.COMBAT);
    }

    private void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!isEnabled() || client.player == null || client.level == null || client.gui.hud.isHidden()) {
            return;
        }
        var camera = client.gameRenderer.mainCamera();
        var matrix = camera.getViewRotationProjectionMatrix(new Matrix4f());
        float width = graphics.guiWidth();
        float height = graphics.guiHeight();
        try (var renderer = new Renderer2D(graphics)) {
            renderer.text.draw("Combat Debug - beta, local only", 8, 8, 9, ACCENT);
            if (showReach.get()) {
                reachCircle(renderer, client.player.position(), camera.position(), matrix,
                        width, height, reach.get(), ACCENT);
                renderer.text.draw("Reach " + reach.get() + "m", 8, 20, 8, MUTED);
            }
            if (showHitboxes.get()) {
                for (Player player : client.level.players()) {
                    if (!Targets.attackable(client, player)) {
                        continue;
                    }
                    var bounds = bounds(player.getBoundingBox(), camera.position(), matrix, width, height);
                    if (bounds == null) {
                        continue;
                    }
                    outline(renderer, bounds, ACCENT);
                    renderer.text.draw(player.getName().getString(), bounds[0], Math.max(8, bounds[1] - 10), 8, MUTED);
                }
            }
        }
    }

    private static float[] bounds(AABB box, Vec3 origin, Matrix4f matrix, float width, float height) {
        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        boolean any = false;
        for (double x : new double[]{box.minX, box.maxX}) {
            for (double y : new double[]{box.minY, box.maxY}) {
                for (double z : new double[]{box.minZ, box.maxZ}) {
                    var projected = project(new Vec3(x, y, z), origin, matrix, width, height);
                    if (projected == null) {
                        continue;
                    }
                    minX = Math.min(minX, projected[0]);
                    minY = Math.min(minY, projected[1]);
                    maxX = Math.max(maxX, projected[0]);
                    maxY = Math.max(maxY, projected[1]);
                    any = true;
                }
            }
        }
        return any ? new float[]{minX, minY, maxX, maxY} : null;
    }

    private static void reachCircle(Renderer2D renderer, Vec3 center, Vec3 origin, Matrix4f matrix,
                                    float width, float height, double radius, int color) {
        float[] previous = null;
        for (int index = 0; index <= CIRCLE_SEGMENTS; index++) {
            double angle = index * Math.PI * 2 / CIRCLE_SEGMENTS;
            var point = center.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
            var projected = project(point, origin, matrix, width, height);
            if (projected == null || farOutside(projected, width, height)) {
                previous = null;
                continue;
            }
            if (previous != null) {
                line(renderer, previous[0], previous[1], projected[0], projected[1], color);
            }
            previous = projected;
        }
    }

    private static float[] project(Vec3 world, Vec3 origin, Matrix4f matrix, float width, float height) {
        var point = new Vector4f((float) (world.x - origin.x), (float) (world.y - origin.y),
                (float) (world.z - origin.z), 1);
        matrix.transform(point);
        if (point.w <= 0.001f || !point.isFinite()) {
            return null;
        }
        float screenX = (point.x / point.w + 1f) * width * 0.5f;
        float screenY = (1f - point.y / point.w) * height * 0.5f;
        return Float.isFinite(screenX + screenY) ? new float[]{screenX, screenY} : null;
    }

    private static boolean farOutside(float[] point, float width, float height) {
        return Math.abs(point[0]) > width * 4 || Math.abs(point[1]) > height * 4;
    }

    private static void line(Renderer2D renderer, float startX, float startY, float endX, float endY, int color) {
        float dx = endX - startX;
        float dy = endY - startY;
        int steps = (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)));
        if (steps < 1 || steps > 256) {
            return;
        }
        for (int index = 0; index <= steps; index++) {
            float fraction = (float) index / steps;
            renderer.fill(startX + dx * fraction, startY + dy * fraction, 1.5f, 1.5f, color);
        }
    }

    private static void outline(Renderer2D renderer, float[] b, int color) {
        float left = b[0];
        float top = b[1];
        float right = b[2];
        float bottom = b[3];
        if (!Float.isFinite(left + top + right + bottom) || right <= left || bottom <= top) {
            return;
        }
        renderer.fill(left, top, right - left, 1, color);
        renderer.fill(left, bottom - 1, right - left, 1, color);
        renderer.fill(left, top, 1, bottom - top, color);
        renderer.fill(right - 1, top, 1, bottom - top, color);
    }

    @EventHandler(priority = 40)
    private void onOverlayRender(OverlayRenderEvent event) {
        render(event.client(), event.graphics());
    }
}
