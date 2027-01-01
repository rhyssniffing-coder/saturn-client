package dev.saturnclient.renderer;

import dev.saturnclient.SaturnClient;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Collects boxes and lines for one frame and draws them through walls, with edges that stay equally thick far away. */
public final class WorldBoxes {
    private static final RenderType SEE_THROUGH = RenderType.create("saturn_work_boxes",
            RenderSetup.builder(RenderPipeline.builder(RenderPipelines.LIGHTNING_SNIPPET)
                    .withLocation(SaturnClient.id("pipeline/work_boxes"))
                    .withDepthStencilState(Optional.empty()).withCull(false)
                    .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).build()).createRenderSetup());
    private static final float LINE = 2, TRACER = 1.5f;
    /** How far before the eye a tracer starts, so it seems to come out of the crosshair. */
    private static final double TRACER_START = .2;

    /** Bit 0 of the index is x, bit 1 y, bit 2 z. */
    private static final int[][] EDGES = {{0, 1}, {2, 3}, {4, 5}, {6, 7}, {0, 2}, {1, 3}, {4, 6}, {5, 7}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
    private static final int[][] FACES = {{0, 1, 3, 2}, {4, 5, 7, 6}, {0, 1, 5, 4}, {2, 3, 7, 6}, {0, 2, 6, 4}, {1, 3, 7, 5}};

    private record Box(AABB box, int line, int fill) {
    }

    private record Tracer(Vec3 to, int color) {
    }

    private final List<Box> boxes = new ArrayList<>();
    private final List<Tracer> tracers = new ArrayList<>();

    /** {@code fill} may be 0 for an outline only. */
    public void box(AABB box, int line, int fill) {
        boxes.add(new Box(box, line, fill));
    }

    public void tracer(Vec3 to, int color) {
        tracers.add(new Tracer(to, color));
    }

    public void draw(Minecraft client, PoseStack pose, LevelRenderState state, SubmitNodeCollector collector) {
        if (boxes.isEmpty() && tracers.isEmpty()) return;
        Vec3 camera = state.cameraRenderState.pos;
        var projection = new Matrix4f(state.cameraRenderState.projectionMatrix).mul(state.cameraRenderState.viewRotationMatrix);
        var inverse = new Matrix4f(projection).invert();
        int width = client.getWindow().getWidth();
        int height = client.getWindow().getHeight();
        var look = client.gameRenderer.mainCamera().forwardVector();
        Vec3 start = new Vec3(look.x(), look.y(), look.z()).scale(TRACER_START);
        collector.submitCustomGeometry(pose, SEE_THROUGH, (transform, vertices) -> {
            var matrix = transform.pose();
            for (Box shown : boxes) {
                AABB box = shown.box().move(camera.scale(-1));
                // Nothing of a box that lies fully behind you can be on the screen.
                if (behind(box, start)) continue;
                Vec3[] c = corners(box);
                if (shown.fill() != 0) for (int[] face : FACES) {
                    for (int corner : face) vertex(vertices, matrix, c[corner], shown.fill());
                }
                for (int[] edge : EDGES) {
                    line(vertices, matrix, ScreenSpaceLine.quad(projection, inverse, c[edge[0]], c[edge[1]], width, height, LINE), shown.line());
                }
            }
            for (Tracer tracer : tracers) {
                line(vertices, matrix, ScreenSpaceLine.quad(projection, inverse, start, tracer.to().subtract(camera), width, height, TRACER), tracer.color());
            }
        });
    }

    private static boolean behind(AABB box, Vec3 look) {
        double x = look.x > 0 ? box.maxX : box.minX, y = look.y > 0 ? box.maxY : box.minY, z = look.z > 0 ? box.maxZ : box.minZ;
        return x * look.x + y * look.y + z * look.z < 0;
    }

    private static void line(VertexConsumer vertices, Matrix4f matrix, Vec3[] quad, int color) {
        if (quad != null) for (Vec3 corner : quad) vertex(vertices, matrix, corner, color);
    }

    private static Vec3[] corners(AABB box) {
        var corners = new Vec3[8];
        for (int i = 0; i < 8; i++) {
            corners[i] = new Vec3((i & 1) == 0 ? box.minX : box.maxX, (i & 2) == 0 ? box.minY : box.maxY, (i & 4) == 0 ? box.minZ : box.maxZ);
        }
        return corners;
    }

    private static void vertex(VertexConsumer vertices, Matrix4f matrix, Vec3 point, int color) {
        vertices.addVertex(matrix, (float) point.x, (float) point.y, (float) point.z).setColor(color);
    }
}
