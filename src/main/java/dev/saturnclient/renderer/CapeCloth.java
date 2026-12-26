package dev.saturnclient.renderer;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.render.CapeModule;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerCapeModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Vector3f;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class CapeCloth {
    private static final int COLUMNS = 11;
    private static final int ROWS = 25;
    private static final int COUNT = COLUMNS * ROWS;
    private static final float WIDTH = 10;
    private static final float LENGTH = 16;
    private static final float SPACING_X = WIDTH / (COLUMNS - 1);
    private static final float SPACING_Y = LENGTH / (ROWS - 1);
    private static final float THICKNESS = 0.4f;
    private static final float HALF = THICKNESS / 2;
    private static final float TEXTURE_WIDTH = 64;
    private static final float TEXTURE_HEIGHT = 32;
    private static final float MODEL_SCALE = 0.9375f;
    private static final float PIXELS_PER_BLOCK = 16 / MODEL_SCALE;
    private static final float STANDING_NECK = 24 * MODEL_SCALE / 16;
    private static final float CROUCHING_NECK = STANDING_NECK - 0.25f;
    private static final float CHEST_SHIFT_Y = -0.053125f * 16;
    private static final float CHEST_SHIFT_Z = 0.06875f * 16;
    private static final float OUTER_ARMOR = 1;
    private static final float INNER_ARMOR = 0.5f;
    private static final float STEP = 1 / 120f;
    private static final float MAX_DELTA = 0.1f;
    private static final float GRAVITY = 9.81f * PIXELS_PER_BLOCK;
    private static final float NORMAL_DRAG = 0.22f;
    private static final float TANGENT_DRAG = 0.6f;
    private static final float DAMPING = 0.99f;
    private static final float TURBULENCE = 0.12f;
    private static final int ITERATIONS = 16;
    private static final float BEND_STIFFNESS = 0.25f;
    private static final float CORNER_RADIUS = 1.2f;
    private static final float CONTACT_FRICTION = 0.85f;
    private static final float WIDTH_BEND_STIFFNESS = 0.8f;
    private static final float TELEPORT = 4;
    private static final float VELOCITY_SMOOTHING = 12;
    private static final float MAX_ACCELERATION = 600;
    private static final float MAX_TURN = 25;
    private static final int PUSH_STEPS = 24;
    private static final float PUSH_STEP = 0.5f;
    private static final long FORGET_NANOS = 5_000_000_000L;
    private static final int[] LINKS = links();
    private static final int LINK_COUNT = LINKS.length / 3;
    private static final float[] LINK_REST = new float[LINK_COUNT];
    private static final float[] LINK_STIFFNESS = new float[LINK_COUNT];
    private static final float SEPARATION = THICKNESS * 2;
    /** Point pairs within this range are remembered, and looked for again once any point has moved DRIFT. */
    private static final float NEARBY = 2.6f;
    private static final float DRIFT = 0.7f;
    /** Mesh detail is this divided by the distance in blocks, so each piece stays a few pixels wide on screen. */
    private static final double DETAIL_RANGE = 12;
    /** Past these distances (in blocks) nobody can see the finest folds, so they are not worked out. */
    private static final double SOLVER_DISTANCE = 8;
    private static final double FAR_DISTANCE = 24;

    static {
        for (int l = 0; l < LINK_COUNT; l++) {
            int a = LINKS[l * 3];
            int b = LINKS[l * 3 + 1];
            int kind = LINKS[l * 3 + 2];
            LINK_REST[l] = (float) Math.sqrt(sq(restX(a) - restX(b)) + sq(restY(a) - restY(b)));
            LINK_STIFFNESS[l] = kind == 1 ? BEND_STIFFNESS : kind == 2 ? WIDTH_BEND_STIFFNESS : 1;
        }
    }

    private static final Map<Integer, Cloth> CLOTHS = new HashMap<>();
    private static final Map<Integer, Cloth> PREVIEW_CLOTHS = new HashMap<>();
    private static boolean preview;

    private CapeCloth() {
    }

    public static boolean submit(SubmitNodeCollector collector, Model<?> model, AvatarRenderState state, PoseStack pose,
                                 RenderType type, int light, int overlay) {
        if (!(model instanceof PlayerCapeModel capeModel) || state.skin == null || state.skin.cape() == null) return false;
        var module = SaturnClient.MODULES.get(CapeModule.class);
        if (!module.isEnabled() || !module.physics() || !CapeTexture.owns(state.skin.cape().texturePath())) return false;
        capeModel.setupAnim(state);
        var root = capeModel.root();
        var body = root.getChild("body");
        var cloth = simulate(state, new Body(state, root, body));
        pose.pushPose();
        try {
            root.translateAndRotate(pose);
            body.translateAndRotate(pose);
            pose.translate(0, 0, 2 / 16f);
            var points = cloth.snapshot();
            int detail = detail(module.quality(), state.distanceToCameraSq);
            collector.submitCustomGeometry(pose, type,
                    (transform, vertices) -> mesh(transform, vertices, points, light, overlay, detail));
        } finally {
            pose.popPose();
        }
        return true;
    }

    private static int[] links() {
        var list = new java.util.ArrayList<int[]>();
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLUMNS; c++) {
                if (c + 1 < COLUMNS) list.add(new int[] {index(c, r), index(c + 1, r), 0});
                if (r + 1 < ROWS) list.add(new int[] {index(c, r), index(c, r + 1), 0});
                if (c + 1 < COLUMNS && r + 1 < ROWS) {
                    list.add(new int[] {index(c, r), index(c + 1, r + 1), 0});
                    list.add(new int[] {index(c + 1, r), index(c, r + 1), 0});
                }
                if (c + 2 < COLUMNS) list.add(new int[] {index(c, r), index(c + 2, r), 2});
                if (r + 2 < ROWS) list.add(new int[] {index(c, r), index(c, r + 2), 1});
            }
        }
        int[] links = new int[list.size() * 3];
        for (int i = 0; i < list.size(); i++) System.arraycopy(list.get(i), 0, links, i * 3, 3);
        return links;
    }

    private static int index(int column, int row) {
        return row * COLUMNS + column;
    }

    private static float restX(int i) {
        return -WIDTH / 2 + (i % COLUMNS) * SPACING_X;
    }

    private static float restY(int i) {
        return (i / COLUMNS) * SPACING_Y;
    }

    public static void preview(boolean active) {
        preview = active;
    }

    private static Cloth simulate(AvatarRenderState state, Body body) {
        long now = System.nanoTime();
        var cloths = preview ? PREVIEW_CLOTHS : CLOTHS;
        cloths.values().removeIf(cloth -> now - cloth.seen > FORGET_NANOS);
        var cloth = cloths.computeIfAbsent(state.id, id -> new Cloth());
        var position = new Vec3(state.x, state.y, state.z);
        float delta = Math.min(MAX_DELTA, (now - cloth.seen) * 1.0e-9f);
        if (cloth.position == null || cloth.position.distanceToSqr(position) > TELEPORT * TELEPORT) {
            cloth.reset(body);
            cloth.yaw = state.bodyRot;
            delta = 0;
        }
        var moved = cloth.position == null ? Vec3.ZERO : position.subtract(cloth.position);
        float turn = Math.clamp(Mth.wrapDegrees(state.bodyRot - cloth.yaw), -MAX_TURN, MAX_TURN);
        cloth.position = position;
        cloth.yaw = state.bodyRot;
        cloth.seen = now;
        double yaw = Math.toRadians(state.bodyRot);
        var back = new Vec3(Math.sin(yaw), 0, -Math.cos(yaw));
        var left = new Vec3(Math.cos(yaw), 0, Math.sin(yaw));
        var world = new Vector3f((float) moved.dot(left), (float) -moved.y, (float) moved.dot(back)).mul(PIXELS_PER_BLOCK);
        var local = body.toCape(world);
        var gravity = body.toCape(new Vector3f(0, GRAVITY, 0));
        var frame = new Frame(Minecraft.getInstance().level, position, back, left, body,
                state.isCrouching ? CROUCHING_NECK : STANDING_NECK);
        cloth.step(delta, local, (float) Math.toRadians(turn), gravity, body, frame,
                iterations(state.distanceToCameraSq));
        return cloth;
    }

    private static int detail(int quality, double distanceSquared) {
        if (distanceSquared < 1) return quality;
        return Math.min(quality, (int) Math.ceil(DETAIL_RANGE / Math.sqrt(distanceSquared)));
    }

    private static int iterations(double distanceSquared) {
        if (distanceSquared > FAR_DISTANCE * FAR_DISTANCE) return ITERATIONS / 4;
        return distanceSquared > SOLVER_DISTANCE * SOLVER_DISTANCE ? ITERATIONS / 2 : ITERATIONS;
    }

    private static void mesh(PoseStack.Pose pose, VertexConsumer vertices, float[] points, int light, int overlay,
                             int sub) {
        int fc = (COLUMNS - 1) * sub + 1;
        int fr = (ROWS - 1) * sub + 1;
        float[] fine = refine(points, sub);
        float[] normals = new float[fc * fr * 3];
        for (int r = 0; r < fr; r++) {
            for (int c = 0; c < fc; c++) {
                int i = fine(fc, c, r);
                int left = fine(fc, Math.max(0, c - 1), r);
                int right = fine(fc, Math.min(fc - 1, c + 1), r);
                int up = fine(fc, c, Math.max(0, r - 1));
                int down = fine(fc, c, Math.min(fr - 1, r + 1));
                float ax = fine[right * 3] - fine[left * 3];
                float ay = fine[right * 3 + 1] - fine[left * 3 + 1];
                float az = fine[right * 3 + 2] - fine[left * 3 + 2];
                float bx = fine[down * 3] - fine[up * 3];
                float by = fine[down * 3 + 1] - fine[up * 3 + 1];
                float bz = fine[down * 3 + 2] - fine[up * 3 + 2];
                float nx = ay * bz - az * by;
                float ny = az * bx - ax * bz;
                float nz = ax * by - ay * bx;
                float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (length < 1.0e-6f) {
                    nx = 0;
                    ny = 0;
                    nz = 1;
                    length = 1;
                }
                normals[i * 3] = nx / length;
                normals[i * 3 + 1] = ny / length;
                normals[i * 3 + 2] = nz / length;
            }
        }
        float[] outer = new float[fc * fr * 3];
        float[] inner = new float[fc * fr * 3];
        for (int i = 0; i < fc * fr; i++) {
            for (int a = 0; a < 3; a++) {
                outer[i * 3 + a] = fine[i * 3 + a] + normals[i * 3 + a] * HALF;
                inner[i * 3 + a] = fine[i * 3 + a] - normals[i * 3 + a] * HALF;
            }
        }
        float stepX = SPACING_X / sub;
        float stepY = SPACING_Y / sub;
        for (int r = 0; r < fr - 1; r++) {
            float vTop = 1 + r * stepY;
            float vBottom = 1 + (r + 1) * stepY;
            for (int c = 0; c < fc - 1; c++) {
                int topLeft = fine(fc, c, r);
                int topRight = topLeft + 1;
                int bottomLeft = topLeft + fc;
                int bottomRight = bottomLeft + 1;
                float uLeft = 11 - c * stepX;
                float uRight = 11 - (c + 1) * stepX;
                emit(vertices, pose, outer, topLeft, uLeft, vTop, normals, 1, light, overlay);
                emit(vertices, pose, outer, topRight, uRight, vTop, normals, 1, light, overlay);
                emit(vertices, pose, outer, bottomRight, uRight, vBottom, normals, 1, light, overlay);
                emit(vertices, pose, outer, bottomLeft, uLeft, vBottom, normals, 1, light, overlay);
                float innerLeft = 12 + c * stepX;
                float innerRight = 12 + (c + 1) * stepX;
                emit(vertices, pose, inner, bottomLeft, innerLeft, vBottom, normals, -1, light, overlay);
                emit(vertices, pose, inner, bottomRight, innerRight, vBottom, normals, -1, light, overlay);
                emit(vertices, pose, inner, topRight, innerRight, vTop, normals, -1, light, overlay);
                emit(vertices, pose, inner, topLeft, innerLeft, vTop, normals, -1, light, overlay);
            }
            for (int side = 0; side < 2; side++) {
                int c = side == 0 ? 0 : fc - 1;
                edge(vertices, pose, outer, inner, fine(fc, c, r), fine(fc, c, r + 1), side == 0 ? 10.85f : 1.15f, vTop,
                        side == 0 ? 10.85f : 1.15f, vBottom, light, overlay);
            }
        }
        for (int end = 0; end < 2; end++) {
            int r = end == 0 ? 0 : fr - 1;
            float v = end == 0 ? 1.15f : 16.85f;
            for (int c = 0; c < fc - 1; c++) {
                edge(vertices, pose, outer, inner, fine(fc, c, r), fine(fc, c + 1, r), 11 - c * stepX, v,
                        11 - (c + 1) * stepX, v, light, overlay);
            }
        }
    }

    private static int fine(int fc, int column, int row) {
        return row * fc + column;
    }

    private static float[] refine(float[] points, int sub) {
        int fc = (COLUMNS - 1) * sub + 1;
        int fr = (ROWS - 1) * sub + 1;
        float[] across = new float[ROWS * fc * 3];
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < fc; c++) {
                int cell = Math.min(c / sub, COLUMNS - 2);
                float t = (c - cell * sub) / (float) sub;
                for (int a = 0; a < 3; a++) {
                    across[(r * fc + c) * 3 + a] = spline(coarse(points, cell - 1, r, a),
                            coarse(points, cell, r, a), coarse(points, cell + 1, r, a), coarse(points, cell + 2, r, a), t);
                }
            }
        }
        float[] fine = new float[fc * fr * 3];
        for (int r = 0; r < fr; r++) {
            int cell = Math.min(r / sub, ROWS - 2);
            float t = (r - cell * sub) / (float) sub;
            for (int c = 0; c < fc; c++) {
                for (int a = 0; a < 3; a++) {
                    fine[fine(fc, c, r) * 3 + a] = spline(row(across, fc, c, cell - 1, a), row(across, fc, c, cell, a),
                            row(across, fc, c, cell + 1, a), row(across, fc, c, cell + 2, a), t);
                }
            }
        }
        return fine;
    }

    private static float coarse(float[] points, int column, int row, int axis) {
        if (column < 0) return 2 * points[index(0, row) * 3 + axis] - points[index(1, row) * 3 + axis];
        if (column >= COLUMNS) {
            return 2 * points[index(COLUMNS - 1, row) * 3 + axis] - points[index(COLUMNS - 2, row) * 3 + axis];
        }
        return points[index(column, row) * 3 + axis];
    }

    private static float row(float[] across, int fc, int column, int row, int axis) {
        if (row < 0) return 2 * across[column * 3 + axis] - across[(fc + column) * 3 + axis];
        if (row >= ROWS) {
            return 2 * across[((ROWS - 1) * fc + column) * 3 + axis]
                    - across[((ROWS - 2) * fc + column) * 3 + axis];
        }
        return across[(row * fc + column) * 3 + axis];
    }

    private static float spline(float p0, float p1, float p2, float p3, float t) {
        float t2 = t * t;
        float t3 = t2 * t;
        return 0.5f * (2 * p1 + (p2 - p0) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2 + (3 * p1 - p0 - 3 * p2 + p3) * t3);
    }

    private static void emit(VertexConsumer vertices, PoseStack.Pose pose, float[] surface, int i, float u, float v,
                             float[] normals, float facing, int light, int overlay) {
        vertices.addVertex(pose, surface[i * 3] / 16, surface[i * 3 + 1] / 16, surface[i * 3 + 2] / 16)
                .setColor(-1).setUv(u / TEXTURE_WIDTH, v / TEXTURE_HEIGHT).setOverlay(overlay).setLight(light)
                .setNormal(pose, normals[i * 3] * facing, normals[i * 3 + 1] * facing, normals[i * 3 + 2] * facing);
    }

    private static void edge(VertexConsumer vertices, PoseStack.Pose pose, float[] outer, float[] inner, int a, int b,
                             float ua, float va, float ub, float vb, int light, int overlay) {
        float ex = outer[b * 3] - outer[a * 3];
        float ey = outer[b * 3 + 1] - outer[a * 3 + 1];
        float ez = outer[b * 3 + 2] - outer[a * 3 + 2];
        float tx = outer[a * 3] - inner[a * 3];
        float ty = outer[a * 3 + 1] - inner[a * 3 + 1];
        float tz = outer[a * 3 + 2] - inner[a * 3 + 2];
        float nx = ey * tz - ez * ty;
        float ny = ez * tx - ex * tz;
        float nz = ex * ty - ey * tx;
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length < 1.0e-6f) return;
        nx /= length;
        ny /= length;
        nz /= length;
        float[][] corners = {
                {outer[a * 3], outer[a * 3 + 1], outer[a * 3 + 2], ua, va},
                {outer[b * 3], outer[b * 3 + 1], outer[b * 3 + 2], ub, vb},
                {inner[b * 3], inner[b * 3 + 1], inner[b * 3 + 2], ub, vb},
                {inner[a * 3], inner[a * 3 + 1], inner[a * 3 + 2], ua, va}};
        for (int pass = 0; pass < 2; pass++) {
            for (int n = 0; n < 4; n++) {
                var corner = corners[pass == 0 ? n : 3 - n];
                float sign = pass == 0 ? 1 : -1;
                vertices.addVertex(pose, corner[0] / 16, corner[1] / 16, corner[2] / 16).setColor(-1)
                        .setUv(corner[3] / TEXTURE_WIDTH, corner[4] / TEXTURE_HEIGHT).setOverlay(overlay).setLight(light)
                        .setNormal(pose, nx * sign, ny * sign, nz * sign);
            }
        }
    }

    private static final class Part {
        private final Vector3f offset;
        private final Matrix3f rotation;
        private final Matrix3f inverse;
        private final Vector3f center;
        private final Vector3f half;
        private final float radius;
        private final boolean backOnly;
        private final boolean downOnly;
        /** The body's downward direction in this part's own space. */
        private final Vector3f down = new Vector3f();

        private Part(ModelPart part, float minX, float maxX, float minY, float maxY, float minZ, float maxZ, float inflate,
                     boolean backOnly) {
            this(part, minX, maxX, minY, maxY, minZ, maxZ, inflate, backOnly, false);
        }

        private Part(ModelPart part, float minX, float maxX, float minY, float maxY, float minZ, float maxZ, float inflate,
                     boolean backOnly, boolean downOnly) {
            offset = new Vector3f(part.x, part.y, part.z);
            rotation = new Matrix3f().rotationZYX(part.zRot, part.yRot, part.xRot);
            inverse = new Matrix3f(rotation).transpose();
            float grow = inflate + HALF;
            center = new Vector3f((minX + maxX) / 2, (minY + maxY) / 2, (minZ + maxZ) / 2);
            half = new Vector3f((maxX - minX) / 2 + grow, (maxY - minY) / 2 + inflate, (maxZ - minZ) / 2 + grow);
            radius = Math.min(CORNER_RADIUS, Math.min(half.x, Math.min(half.y, half.z)));
            this.backOnly = backOnly;
            this.downOnly = downOnly;
        }

        private static float exitAlong(float position, float direction, float extent) {
            if (Math.abs(direction) < 1.0e-5f) return Float.MAX_VALUE;
            return ((direction > 0 ? extent : -extent) - position) / direction;
        }

        /** Moves the body's scratch point out of this part; false when it was not inside. */
        private boolean push(Body body) {
            float ox = body.x - offset.x;
            float oy = body.y - offset.y;
            float oz = body.z - offset.z;
            // Depth first: almost every cape point is behind the body, so most tests end here.
            float lz = inverse.m02 * ox + (inverse.m12 * oy + inverse.m22 * oz) - center.z;
            if (Math.abs(lz) >= half.z) return false;
            float lx = inverse.m00 * ox + (inverse.m10 * oy + inverse.m20 * oz) - center.x;
            if (Math.abs(lx) >= half.x) return false;
            float ly = inverse.m01 * ox + (inverse.m11 * oy + inverse.m21 * oz) - center.y;
            if (Math.abs(ly) >= half.y) return false;
            if (downOnly) {
                float exit = exitAlong(lx, down.x, half.x);
                exit = Math.min(exit, exitAlong(ly, down.y, half.y));
                exit = Math.min(exit, exitAlong(lz, down.z, half.z));
                if (exit == Float.MAX_VALUE) return false;
                body.x += body.down.x * exit;
                body.y += body.down.y * exit;
                body.z += body.down.z * exit;
                return true;
            }
            if (backOnly) {
                lz = half.z;
            } else {
                float qx = Math.abs(lx) - (half.x - radius);
                float qy = Math.abs(ly) - (half.y - radius);
                float qz = Math.abs(lz) - (half.z - radius);
                float ex = Math.max(qx, 0);
                float ey = Math.max(qy, 0);
                float ez = Math.max(qz, 0);
                float outside = (float) Math.sqrt(ex * ex + ey * ey + ez * ez);
                float distance = outside + Math.min(Math.max(qx, Math.max(qy, qz)), 0) - radius;
                if (distance >= 0) return false;
                float gx = 0;
                float gy = 0;
                float gz = 0;
                if (outside > 1.0e-6f) {
                    gx = ex / outside;
                    gy = ey / outside;
                    gz = ez / outside;
                } else if (qx >= qy && qx >= qz) {
                    gx = 1;
                } else if (qy >= qz) {
                    gy = 1;
                } else {
                    gz = 1;
                }
                lx += Math.copySign(gx, lx) * -distance;
                ly += Math.copySign(gy, ly) * -distance;
                lz += Math.copySign(gz, lz) * -distance;
            }
            lx += center.x;
            ly += center.y;
            lz += center.z;
            body.x = rotation.m00 * lx + (rotation.m10 * ly + rotation.m20 * lz) + offset.x;
            body.y = rotation.m01 * lx + (rotation.m11 * ly + rotation.m21 * lz) + offset.y;
            body.z = rotation.m02 * lx + (rotation.m12 * ly + rotation.m22 * lz) + offset.z;
            return true;
        }
    }

    private static final class Body {
        private final Matrix3f rotation;
        private final Matrix3f inverse;
        private final Vector3f bodyOffset;
        private final Vector3f origin;
        private final float anchorZ;
        private final float[] anchors = new float[COLUMNS * 3];
        private final Part[] parts;
        private final Vector3f down;
        // The point being pushed around, in model space. Kept here so collisions create no objects.
        private float x;
        private float y;
        private float z;

        private Body(AvatarRenderState state, ModelPart root, ModelPart body) {
            boolean chest = state.chestEquipment != null && !state.chestEquipment.isEmpty();
            boolean legs = state.legsEquipment != null && !state.legsEquipment.isEmpty();
            boolean feet = state.feetEquipment != null && !state.feetEquipment.isEmpty();
            float torsoArmor = chest ? OUTER_ARMOR : legs ? INNER_ARMOR : 0;
            float legArmor = feet ? OUTER_ARMOR : legs ? INNER_ARMOR : 0;
            float headArmor = state.headEquipment != null && !state.headEquipment.isEmpty() ? OUTER_ARMOR : 0;
            rotation = new Matrix3f().rotationZYX(body.zRot, body.yRot, body.xRot);
            inverse = new Matrix3f(rotation).transpose();
            down = rotation.transform(new Vector3f(0, 1, 0));
            bodyOffset = new Vector3f(body.x, body.y, body.z);
            origin = new Vector3f(0, chest ? CHEST_SHIFT_Y : 0, 2 + (chest ? CHEST_SHIFT_Z : 0));
            anchorZ = 2 + torsoArmor + HALF - origin.z;
            parts = new Part[] {
                    new Part(root.getChild("head"), -4, 4, -8, 0, -4, 4, headArmor, false, true),
                    new Part(root.getChild("right_leg"), -2, 2, 0, 12, -2, 2, legArmor, false),
                    new Part(root.getChild("left_leg"), -2, 2, 0, 12, -2, 2, legArmor, false),
                    new Part(body, -8, 8, 0, 12, -2, 2, torsoArmor, true)};
            parts[0].inverse.transform(down, parts[0].down);
            for (int c = 0; c < COLUMNS; c++) {
                load(restX(c), 0, anchorZ);
                parts[0].push(this);
                store(anchors, c * 3);
            }
        }

        private Vector3f toCape(Vector3f model) {
            return inverse.transform(new Vector3f(model));
        }

        private boolean collide(float[] p, int i) {
            int o = i * 3;
            load(p[o], p[o + 1], p[o + 2]);
            boolean moved = false;
            for (var part : parts) moved |= part.push(this);
            if (moved) store(p, o);
            return moved;
        }

        /** Puts a cape-space point into the scratch point. */
        private void load(float capeX, float capeY, float capeZ) {
            float ox = capeX + origin.x;
            float oy = capeY + origin.y;
            float oz = capeZ + origin.z;
            x = rotation.m00 * ox + (rotation.m10 * oy + rotation.m20 * oz) + bodyOffset.x;
            y = rotation.m01 * ox + (rotation.m11 * oy + rotation.m21 * oz) + bodyOffset.y;
            z = rotation.m02 * ox + (rotation.m12 * oy + rotation.m22 * oz) + bodyOffset.z;
        }

        /** Writes the scratch point back as a cape-space point. */
        private void store(float[] target, int o) {
            float ox = x - bodyOffset.x;
            float oy = y - bodyOffset.y;
            float oz = z - bodyOffset.z;
            target[o] = inverse.m00 * ox + (inverse.m10 * oy + inverse.m20 * oz) - origin.x;
            target[o + 1] = inverse.m01 * ox + (inverse.m11 * oy + inverse.m21 * oz) - origin.y;
            target[o + 2] = inverse.m02 * ox + (inverse.m12 * oy + inverse.m22 * oz) - origin.z;
        }
    }

    private static final class Frame {
        private final Level level;
        private final Vec3 position;
        private final Vec3 back;
        private final Vec3 left;
        private final Body body;
        private final float neck;
        // A cape only touches a handful of blocks, so each one is looked up once per frame.
        private final Map<BlockPos, List<AABB>> boxes = new HashMap<>();
        private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        private List<AABB> last;

        private Frame(Level level, Vec3 position, Vec3 back, Vec3 left, Body body, float neck) {
            this.level = level;
            this.position = position;
            this.back = back;
            this.left = left;
            this.body = body;
            this.neck = neck;
        }

        private boolean blocked(float x, float y, float z) {
            if (level == null) return false;
            body.load(x, y, z);
            float behind = body.z / PIXELS_PER_BLOCK;
            float beside = body.x / PIXELS_PER_BLOCK;
            double worldX = position.x + back.x * behind + left.x * beside;
            double worldY = position.y + neck - (body.y - body.bodyOffset.y) / PIXELS_PER_BLOCK;
            double worldZ = position.z + back.z * behind + left.z * beside;
            int blockX = Mth.floor(worldX);
            int blockY = Mth.floor(worldY);
            int blockZ = Mth.floor(worldZ);
            if (last == null || cursor.getX() != blockX || cursor.getY() != blockY || cursor.getZ() != blockZ) {
                cursor.set(blockX, blockY, blockZ);
                last = boxes.get(cursor);
                if (last == null) {
                    last = level.getBlockState(cursor).getCollisionShape(level, cursor).toAabbs();
                    boxes.put(cursor.immutable(), last);
                }
            }
            for (int i = 0; i < last.size(); i++) {
                if (last.get(i).contains(worldX - blockX, worldY - blockY, worldZ - blockZ)) return true;
            }
            return false;
        }
    }

    private static final class Cloth {
        /** Where the points were when the nearby pairs were last collected. */
        private final float[] surveyed = new float[COUNT * 3];
        private int[] pairs = new int[2048];
        private int pairCount = -1;
        private final float[] p = new float[COUNT * 3];
        private final float[] previous = new float[COUNT * 3];
        private final float[] normals = new float[COUNT * 3];
        private final float[] contact = new float[COUNT * 3];
        private Vec3 position;
        private float yaw;
        private float pending;
        private float time;
        private final Vector3f player = new Vector3f();
        private long seen = System.nanoTime();

        private void reset(Body body) {
            for (int i = 0; i < COUNT; i++) {
                p[i * 3] = previous[i * 3] = restX(i);
                p[i * 3 + 1] = previous[i * 3 + 1] = restY(i);
                p[i * 3 + 2] = previous[i * 3 + 2] = body.anchorZ;
            }
            pending = 0;
            player.zero();
        }

        private float[] snapshot() {
            return p.clone();
        }

        private void step(float delta, Vector3f moved, float turn, Vector3f gravity, Body body, Frame frame,
                          int iterations) {
            if (delta <= 0) return;
            float blend = Math.min(1, delta * VELOCITY_SMOOTHING);
            var smooth = new Vector3f(moved).div(delta).sub(player).mul(blend).add(player);
            var accel = new Vector3f(smooth).sub(player).div(delta);
            if (accel.length() > MAX_ACCELERATION) accel.normalize(MAX_ACCELERATION);
            player.set(smooth);
            float spin = turn / delta;
            pending += delta;
            while (pending >= STEP) {
                pending -= STEP;
                time += STEP;
                integrate(gravity, accel, spin, body);
                solve(body, iterations);
                if (iterations > ITERATIONS / 4) separate();
            }
            for (int i = COLUMNS; i < COUNT; i++) push(i, frame);
        }

        private void computeNormals() {
            for (int r = 0; r < ROWS; r++) {
                for (int c = 0; c < COLUMNS; c++) {
                    int i = index(c, r);
                    int left = index(Math.max(0, c - 1), r);
                    int right = index(Math.min(COLUMNS - 1, c + 1), r);
                    int up = index(c, Math.max(0, r - 1));
                    int down = index(c, Math.min(ROWS - 1, r + 1));
                    float ax = p[right * 3] - p[left * 3];
                    float ay = p[right * 3 + 1] - p[left * 3 + 1];
                    float az = p[right * 3 + 2] - p[left * 3 + 2];
                    float bx = p[down * 3] - p[up * 3];
                    float by = p[down * 3 + 1] - p[up * 3 + 1];
                    float bz = p[down * 3 + 2] - p[up * 3 + 2];
                    float nx = ay * bz - az * by;
                    float ny = az * bx - ax * bz;
                    float nz = ax * by - ay * bx;
                    float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                    if (length < 1.0e-6f) {
                        normals[i * 3] = 0;
                        normals[i * 3 + 1] = 0;
                        normals[i * 3 + 2] = 1;
                    } else {
                        normals[i * 3] = nx / length;
                        normals[i * 3 + 1] = ny / length;
                        normals[i * 3 + 2] = nz / length;
                    }
                }
            }
        }

        private void integrate(Vector3f gravity, Vector3f accel, float spin, Body body) {
            computeNormals();
            float dt2 = STEP * STEP;
            for (int i = COLUMNS; i < COUNT; i++) {
                int o = i * 3;
                float vx = (p[o] - previous[o]) * DAMPING;
                float vy = (p[o + 1] - previous[o + 1]) * DAMPING;
                float vz = (p[o + 2] - previous[o + 2]) * DAMPING;
                float airX = vx / STEP + player.x + spin * p[o + 2];
                float airY = vy / STEP + player.y;
                float airZ = vz / STEP + player.z - spin * p[o];
                float nx = normals[o];
                float ny = normals[o + 1];
                float nz = normals[o + 2];
                float normalSpeed = airX * nx + airY * ny + airZ * nz;
                float pressure = -NORMAL_DRAG * normalSpeed * Math.abs(normalSpeed);
                float tangentX = airX - normalSpeed * nx;
                float tangentY = airY - normalSpeed * ny;
                float tangentZ = airZ - normalSpeed * nz;
                float speed = (float) Math.sqrt(airX * airX + airY * airY + airZ * airZ);
                float gust = TURBULENCE * speed * (float) (Math.sin(time * 11.3 + i * 0.37) + Math.sin(time * 17.9 - i * 0.61));
                float fx = pressure * nx - TANGENT_DRAG * tangentX - accel.x;
                float fy = gravity.y + pressure * ny - TANGENT_DRAG * tangentY - accel.y;
                float fz = gravity.z + pressure * nz - TANGENT_DRAG * tangentZ - accel.z + gust;
                previous[o] = p[o];
                previous[o + 1] = p[o + 1];
                previous[o + 2] = p[o + 2];
                p[o] += vx + fx * dt2;
                p[o + 1] += vy + fy * dt2;
                p[o + 2] += vz + fz * dt2;
            }
        }

        private void solve(Body body, int iterations) {
            for (int iteration = 0; iteration < iterations; iteration++) {
                for (int c = 0; c < COLUMNS; c++) {
                    int o = c * 3;
                    p[o] = body.anchors[o];
                    p[o + 1] = body.anchors[o + 1];
                    p[o + 2] = body.anchors[o + 2];
                }
                for (int l = 0; l < LINK_COUNT; l++) {
                    int a = LINKS[l * 3];
                    int b = LINKS[l * 3 + 1];
                    float stiffness = LINK_STIFFNESS[l];
                    float rest = LINK_REST[l];
                    int oa = a * 3;
                    int ob = b * 3;
                    float dx = p[ob] - p[oa];
                    float dy = p[ob + 1] - p[oa + 1];
                    float dz = p[ob + 2] - p[oa + 2];
                    float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (length < 1.0e-6f) continue;
                    float error = (length - rest) / length * stiffness;
                    boolean pinnedA = a < COLUMNS;
                    boolean pinnedB = b < COLUMNS;
                    float shareA = pinnedA ? 0 : pinnedB ? 1 : 0.5f;
                    float shareB = pinnedB ? 0 : pinnedA ? 1 : 0.5f;
                    p[oa] += dx * error * shareA;
                    p[oa + 1] += dy * error * shareA;
                    p[oa + 2] += dz * error * shareA;
                    p[ob] -= dx * error * shareB;
                    p[ob + 1] -= dy * error * shareB;
                    p[ob + 2] -= dz * error * shareB;
                }
                for (int i = COLUMNS; i < COUNT; i++) {
                    int c = i % COLUMNS;
                    int o = i * 3;
                    float limit = restY(i);
                    int a = c * 3;
                    float dx = p[o] - body.anchors[a];
                    float dy = p[o + 1] - body.anchors[a + 1];
                    float dz = p[o + 2] - body.anchors[a + 2];
                    float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (length > limit) {
                        float scale = limit / length;
                        p[o] = body.anchors[a] + dx * scale;
                        p[o + 1] = body.anchors[a + 1] + dy * scale;
                        p[o + 2] = body.anchors[a + 2] + dz * scale;
                    }
                }
                for (int i = COLUMNS; i < COUNT; i++) {
                    int o = i * 3;
                    float beforeX = p[o];
                    float beforeY = p[o + 1];
                    float beforeZ = p[o + 2];
                    if (body.collide(p, i)) {
                        contact[o] += p[o] - beforeX;
                        contact[o + 1] += p[o + 1] - beforeY;
                        contact[o + 2] += p[o + 2] - beforeZ;
                    }
                }
            }
            for (int o = COLUMNS * 3; o < COUNT * 3; o++) {
                previous[o] += contact[o] * CONTACT_FRICTION;
                contact[o] = 0;
            }
        }

        /** Keeps layers of the cape apart. */
        private void separate() {
            if (pairCount < 0 || drifted()) survey();
            for (int n = 0; n < pairCount; n += 2) separate(pairs[n], pairs[n + 1]);
        }

        private boolean drifted() {
            for (int o = COLUMNS * 3; o < COUNT * 3; o += 3) {
                if (sq(p[o] - surveyed[o]) + sq(p[o + 1] - surveyed[o + 1]) + sq(p[o + 2] - surveyed[o + 2]) > DRIFT * DRIFT) return true;
            }
            return false;
        }

        /** Collects the pairs that could touch soon. Comparing every point with every other is slow, so it is done rarely. */
        private void survey() {
            System.arraycopy(p, 0, surveyed, 0, p.length);
            pairCount = 0;
            for (int a = COLUMNS; a < COUNT; a++) {
                int column = a % COLUMNS;
                int row = a / COLUMNS;
                int oa = a * 3;
                for (int b = a + 1; b < COUNT; b++) {
                    int ob = b * 3;
                    if (sq(p[ob] - p[oa]) + sq(p[ob + 1] - p[oa + 1]) + sq(p[ob + 2] - p[oa + 2]) >= NEARBY * NEARBY) continue;
                    if (Math.abs(column - b % COLUMNS) <= 1 && Math.abs(row - b / COLUMNS) <= 1) continue;
                    if (pairCount + 2 > pairs.length) pairs = Arrays.copyOf(pairs, pairs.length * 2);
                    pairs[pairCount++] = oa;
                    pairs[pairCount++] = ob;
                }
            }
        }

        private void separate(int oa, int ob) {
            float dx = p[ob] - p[oa];
            float dy = p[ob + 1] - p[oa + 1];
            float dz = p[ob + 2] - p[oa + 2];
            float squared = dx * dx + dy * dy + dz * dz;
            if (squared >= SEPARATION * SEPARATION || squared < 1.0e-10f) return;
            float length = (float) Math.sqrt(squared);
            float correction = (SEPARATION - length) / length / 2;
            p[oa] -= dx * correction;
            p[oa + 1] -= dy * correction;
            p[oa + 2] -= dz * correction;
            p[ob] += dx * correction;
            p[ob + 1] += dy * correction;
            p[ob + 2] += dz * correction;
        }

        private void push(int i, Frame frame) {
            int o = i * 3;
            if (!frame.blocked(p[o], p[o + 1], p[o + 2])) return;
            for (int n = 1; n <= PUSH_STEPS; n++) {
                float distance = n * PUSH_STEP;
                if (!frame.blocked(p[o], p[o + 1] - distance, p[o + 2])) {
                    p[o + 1] -= distance;
                    settle(o);
                    return;
                }
                if (!frame.blocked(p[o], p[o + 1], p[o + 2] - distance)) {
                    p[o + 2] -= distance;
                    settle(o);
                    return;
                }
            }
        }

        private void settle(int o) {
            previous[o] = p[o];
            previous[o + 1] = p[o + 1];
            previous[o + 2] = p[o + 2];
        }
    }

    private static float sq(float value) {
        return value * value;
    }
}
