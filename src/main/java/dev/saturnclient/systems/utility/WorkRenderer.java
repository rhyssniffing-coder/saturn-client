package dev.saturnclient.systems.utility;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.ThemeColors;
import dev.saturnclient.renderer.WorldBoxes;
import dev.saturnclient.systems.modules.Module;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Draws what the utility bots are about to do into the world: areas, targets and see-through blocks. */
public final class WorkRenderer {
    private static final int FULL_BRIGHT = 0xF000F0;

    private record Ghost(GhostBlocks blocks, BlockPos origin) {
    }

    private final WorldBoxes boxes = new WorldBoxes();
    private Ghost ghost;

    private WorkRenderer() {
    }

    /** {@code fill} may be 0 for an outline only. */
    void box(AABB box, int line, int fill) {
        boxes.box(box, line, fill);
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
        boxes.draw(client, pose, state, collector);
    }
}
