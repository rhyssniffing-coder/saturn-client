package dev.saturnclient.systems.utility;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Real block models, drawn half see-through. Sides between two solid ghost blocks are left out. */
final class GhostBlocks {
    private static final int ALPHA = 0xB0000000;
    private static final int LIMIT = 24_000;

    private float[] points = new float[0];
    private int[] colors = new int[0];
    private Direction[] sides = new Direction[0];
    private int quads;

    int quads() {
        return quads;
    }

    /** {@code at} answers with the ghost at a position, or null; positions are relative to the origin used for drawing. */
    void build(Iterable<BlockPos> blocks, Function<BlockPos, BlockState> at) {
        var client = Minecraft.getInstance();
        var models = client.getModelManager().getBlockStateModelSet();
        var tints = client.getBlockColors();
        var random = RandomSource.create(42);
        var parts = new ArrayList<BlockStateModelPart>();
        var points = new it.unimi.dsi.fastutil.floats.FloatArrayList();
        var colors = new it.unimi.dsi.fastutil.ints.IntArrayList();
        var sides = new ArrayList<Direction>();
        for (BlockPos pos : blocks) {
            BlockState state = at.apply(pos);
            if (state == null || state.isAir()) continue;
            parts.clear();
            models.get(state).collectParts(random, parts);
            for (BlockStateModelPart part : parts) {
                for (int face = 0; face <= Direction.values().length; face++) {
                    Direction side = face == Direction.values().length ? null : Direction.values()[face];
                    if (side != null && hidden(at.apply(pos.relative(side)))) continue;
                    add(part.getQuads(side), pos, state, tints, points, colors, sides);
                }
            }
            if (sides.size() > LIMIT) break;
        }
        this.points = points.toFloatArray();
        this.colors = colors.toIntArray();
        this.sides = sides.toArray(Direction[]::new);
        quads = sides.size();
    }

    private static boolean hidden(BlockState neighbour) {
        return neighbour != null && neighbour.isSolidRender();
    }

    private static void add(List<BakedQuad> found, BlockPos pos, BlockState state, net.minecraft.client.color.block.BlockColors tints,
                            it.unimi.dsi.fastutil.floats.FloatArrayList points, it.unimi.dsi.fastutil.ints.IntArrayList colors, List<Direction> sides) {
        for (BakedQuad quad : found) {
            int color = 0xFFFFFF;
            if (quad.materialInfo().isTinted()) {
                var tint = tints.getTintSource(state, quad.materialInfo().tintIndex());
                if (tint != null) color = tint.color(state);
            }
            float shade = switch (quad.direction()) {
                case UP -> 1;
                case DOWN -> .55f;
                case NORTH, SOUTH -> .82f;
                default -> .68f;
            };
            int red = (int) ((color >> 16 & 255) * shade * .9f), green = (int) ((color >> 8 & 255) * shade * .96f), blue = (int) ((color & 255) * shade);
            for (int corner = 0; corner < 4; corner++) {
                var point = quad.position(corner);
                points.add(point.x() + pos.getX());
                points.add(point.y() + pos.getY());
                points.add(point.z() + pos.getZ());
                points.add(UVPair.unpackU(quad.packedUV(corner)));
                points.add(UVPair.unpackV(quad.packedUV(corner)));
            }
            colors.add(ALPHA | red << 16 | green << 8 | blue);
            sides.add(quad.direction());
        }
    }

    void draw(PoseStack.Pose pose, VertexConsumer vertices, float x, float y, float z, int light, int overlay) {
        int at = 0;
        for (int quad = 0; quad < quads; quad++) {
            Direction side = sides[quad];
            for (int corner = 0; corner < 4; corner++, at += 5) {
                vertices.addVertex(pose, points[at] + x, points[at + 1] + y, points[at + 2] + z).setColor(colors[quad])
                        .setUv(points[at + 3], points[at + 4]).setOverlay(overlay).setLight(light)
                        .setNormal(pose, side.getStepX(), side.getStepY(), side.getStepZ());
            }
        }
    }
}
