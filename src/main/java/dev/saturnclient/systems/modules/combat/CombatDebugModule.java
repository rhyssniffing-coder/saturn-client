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
 * Debug-only reach and hitbox overlay. Disabled by default and not a combat
 * aid; it only draws local projected information for beta inspection.
 */
public final class CombatDebugModule extends Module {
    private static final int ACCENT = 0xFF62C7FF;
    private static final int MUTED = 0xFF9AA5B1;

    private final BooleanSetting showReach = addSetting(new BooleanSetting("Show reach", true));
    private final BooleanSetting showHitboxes = addSetting(new BooleanSetting("Show hitboxes", true));
    private final IntSetting reach = addSetting(new IntSetting("Reach", 3, 1, 6));

    public CombatDebugModule() {
        super("Combat Debug", "Debug-only reach and hitbox visualization for local beta inspection; no bypass claimed.", Category.COMBAT);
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
            renderer.text.draw("Combat Debug - local only", 8, 8, 9, ACCENT);
            if (showReach.get()) {
                float radius = Math.min(width, height) * (reach.get() / 16f);
                ring(renderer, width / 2f, height / 2f, radius, ACCENT);
                renderer.text.draw("Reach " + reach.get() + "m", width / 2f + 6, height / 2f + 6, 8, MUTED);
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
                    var point = new Vector4f((float) (x - origin.x), (float) (y - origin.y),
                            (float) (z - origin.z), 1);
                    matrix.transform(point);
                    if (point.w <= 0.001f || !point.isFinite()) {
                        continue;
                    }
                    float screenX = (point.x / point.w + 1f) * width * 0.5f;
                    float screenY = (1f - point.y / point.w) * height * 0.5f;
                    minX = Math.min(minX, screenX);
                    minY = Math.min(minY, screenY);
                    maxX = Math.max(maxX, screenX);
                    maxY = Math.max(maxY, screenY);
                    any = true;
                }
            }
        }
        return any ? new float[]{minX, minY, maxX, maxY} : null;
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

    private static void ring(Renderer2D renderer, float centerX, float centerY, float radius, int color) {
        int segments = 72;
        for (int index = 0; index < segments; index++) {
            double angle = index * Math.PI * 2 / segments;
            float x = centerX + (float) Math.cos(angle) * radius;
            float y = centerY + (float) Math.sin(angle) * radius;
            renderer.fill(x - 1, y - 1, 2, 2, color);
        }
    }

    @EventHandler(priority = 40)
    private void onOverlayRender(OverlayRenderEvent event) {
        render(event.client(), event.graphics());
    }
}
