package dev.saturnclient.systems.utility;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.ScreenSpaceLine;
import dev.saturnclient.renderer.ThemeColors;
import dev.saturnclient.systems.modules.Module;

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
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/** Draws what the utility bots are about to do into the world: areas, targets and see-through blocks. */
public final class WorkRenderer {
    private static final RenderType SEE_THROUGH = RenderType.create("saturn_work_boxes",
            RenderSetup.builder(RenderPipeline.builder(RenderPipelines.LIGHTNING_SNIPPET)
                    .withLocation(SaturnClient.id("pipeline/work_boxes"))
                    .withDepthStencilState(java.util.Optional.empty()).withCull(false)
                    .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).build()).createRenderSetup());
    private static final float LINE = 2;
    private static final int FULL_BRIGHT = 0xF000F0;

    private record Box(AABB box, int line, int fill) {
    }

    private record Ghost(GhostBlocks blocks, BlockPos origin) {
    }

    private final List<Box> boxes = new ArrayList<>();
    private Ghost ghost;

    private WorkRenderer() {
    }

    /** {@code fill} may be 0 for an outline only. */
    void box(AABB box, int line, int fill) {
        boxes.add(new Box(box, line, fill));
    }

    void block(BlockPos pos, int line) {
        box(new AABB(pos).inflate(.003), line, (line & 0xFFFFFF) | 0x30000000);
    }

    void ghosts(GhostBlocks blocks, BlockPos origin) {
        ghost = new Ghost(blocks, origin);
    }

    static int accent() {
        return ThemeColors.primary() | 0xFF000000;
    }

    public static void submit(PoseStack pose, LevelRenderState state, SubmitNodeCollector collector) {
        var client = Minecraft.getInstance();
        if (state.cameraRenderState.isPanoramicMode || client.level == null || client.player == null) return;
        var renderer = new WorkRenderer();
        for (Module module : SaturnClient.MODULES.modules()) if (module instanceof WorkBotModule bot) bot.overlay(renderer);
        renderer.draw(client, pose, state, collector);
    }

    private void draw(Minecraft client, PoseStack pose, LevelRenderState state, SubmitNodeCollector collector) {
        Vec3 camera = state.cameraRenderState.pos;
        if (ghost != null && ghost.blocks().quads() > 0) {
            Ghost shown = ghost;
            collector.submitCustomGeometry(pose, RenderTypes.entityTranslucentCull(TextureAtlas.LOCATION_BLOCKS), (transform, vertices) ->
                    shown.blocks().draw(transform, vertices, (float) (shown.origin().getX() - camera.x), (float) (shown.origin().getY() - camera.y),
                            (float) (shown.origin().getZ() - camera.z), FULL_BRIGHT, OverlayTexture.NO_OVERLAY));
        }
        if (boxes.isEmpty()) return;
        var projection = new Matrix4f(state.cameraRenderState.projectionMatrix).mul(state.cameraRenderState.viewRotationMatrix);
        var inverse = new Matrix4f(projection).invert();
        int width = client.getWindow().getWidth();
        int height = client.getWindow().getHeight();
        collector.submitCustomGeometry(pose, SEE_THROUGH, (transform, vertices) -> {
            var matrix = transform.pose();
            for (Box shown : boxes) {
                AABB box = shown.box().move(camera.scale(-1));
                Vec3[] c = corners(box);
                if (shown.fill() != 0) for (int[] face : FACES) {
                    for (int corner : face) vertex(vertices, matrix, c[corner], shown.fill());
                }
                for (int[] edge : EDGES) {
                    Vec3[] quad = ScreenSpaceLine.quad(projection, inverse, c[edge[0]], c[edge[1]], width, height, LINE);
                    if (quad != null) for (Vec3 corner : quad) vertex(vertices, matrix, corner, shown.line());
                }
            }
        });
    }

    /** Bit 0 of the index is x, bit 1 y, bit 2 z. */
    private static final int[][] EDGES = {{0, 1}, {2, 3}, {4, 5}, {6, 7}, {0, 2}, {1, 3}, {4, 6}, {5, 7}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
    private static final int[][] FACES = {{0, 1, 3, 2}, {4, 5, 7, 6}, {0, 1, 5, 4}, {2, 3, 7, 6}, {0, 2, 6, 4}, {1, 3, 7, 5}};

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
