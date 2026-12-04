package dev.saturnclient.renderer;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;

import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * A real 3D, blocky Minecraft player built from the signed-in account's skin.
 * Every cuboid (both skin layers, plus an optional cape) is rotated in 3D,
 * back-face culled, lit, depth sorted and drawn as textured quads with an
 * orthographic projection, so the skin pixels map exactly like in game.
 */
public final class ObservatoryPlayerModel {
    private static final float DEG = (float) Math.PI / 180f;
    private static final float CAMERA_PITCH = 9 * DEG;
    /** Light from the upper left, slightly in front of the model. */
    private static final float LIGHT_X = -0.46f, LIGHT_Y = 0.62f, LIGHT_Z = 0.64f;

    private static UUID requestedProfile;
    private static Identifier skinTexture;
    private static PlayerModelType model = PlayerModelType.WIDE;

    private ObservatoryPlayerModel() {
    }

    /** Pose for one frame. Angles are in degrees. */
    public record Pose(float bodyYaw, float headYaw, float headPitch, float time, float breathe) {
    }

    private record Face(Identifier texture, float[] xs, float[] ys, float[] us, float[] vs, float depth, int tint) {
    }

    /**
     * Draws the player standing with its feet at ({@code feetX}, {@code feetY});
     * {@code scale} is GUI units per skin pixel (the model is 32 pixels tall).
     */
    public static void render(Renderer2D renderer, float feetX, float feetY, float scale, Pose pose,
                              Identifier cape, int rimColor) {
        Minecraft minecraft = Minecraft.getInstance();
        Identifier skin = skin(minecraft);
        if (skin == null) return;
        AbstractTexture texture = minecraft.getTextureManager().getTexture(skin);
        if (texture.getTextureView() == null || texture.getTexture() == null) return;
        int textureWidth = Math.max(1, texture.getTexture().getWidth(0));
        int textureHeight = Math.max(1, texture.getTexture().getHeight(0));
        boolean legacy = textureHeight * 2 <= textureWidth;
        // Skin UVs are authored on a 64x64 (or 64x32) grid; HD skins scale proportionally.
        float uScale = 1f / 64f;
        float vScale = 1f / (legacy ? 32f : 64f);

        List<Face> faces = new ArrayList<>(96);
        float t = pose.time();
        float bob = pose.breathe() * (float) Math.sin(t * 1.9f) * 0.22f;
        float armSwingX = (float) Math.sin(t * 1.15f) * 3.2f * DEG;
        float armRoll = (2.6f + (float) Math.cos(t * 1.5f) * 1.6f) * DEG;
        int arm = model == PlayerModelType.SLIM ? 3 : 4;
        float yaw = pose.bodyYaw() * DEG;

        Transform body = new Transform(yaw, 0, 0, 0, 0, 0, 0, bob);
        Transform head = new Transform(yaw, pose.headPitch() * DEG, pose.headYaw() * DEG, 0, 0, 24, 0, bob);

        // Legs (no breathing so the feet stay planted on the podium).
        Transform rightLeg = new Transform(yaw, 0, 0, 0, -2, 12, 0, 0);
        Transform leftLeg = new Transform(yaw, 0, 0, 0, 2, 12, 0, 0);
        box(faces, skin, rightLeg, -2, -12, -2, 4, 12, 4, 0, 16, uScale, vScale, 0, rimColor);
        box(faces, skin, leftLeg, -2, -12, -2, 4, 12, 4, legacy ? 0 : 16, legacy ? 16 : 48, uScale, vScale, 0, rimColor);
        if (!legacy) {
            box(faces, skin, rightLeg, -2, -12, -2, 4, 12, 4, 0, 32, uScale, vScale, 0.25f, rimColor);
            box(faces, skin, leftLeg, -2, -12, -2, 4, 12, 4, 0, 48, uScale, vScale, 0.25f, rimColor);
        }

        box(faces, skin, body, -4, 12, -2, 8, 12, 4, 16, 16, uScale, vScale, 0, rimColor);
        if (!legacy) box(faces, skin, body, -4, 12, -2, 8, 12, 4, 16, 32, uScale, vScale, 0.25f, rimColor);

        Transform rightArm = new Transform(yaw, armSwingX, 0, -armRoll, -5, 22, 0, bob);
        Transform leftArm = new Transform(yaw, -armSwingX, 0, armRoll, 5, 22, 0, bob);
        float rightArmX = -arm + 1;
        box(faces, skin, rightArm, rightArmX, -10, -2, arm, 12, 4, 40, 16, uScale, vScale, 0, rimColor);
        box(faces, skin, leftArm, -1, -10, -2, arm, 12, 4, legacy ? 40 : 32, legacy ? 16 : 48, uScale, vScale, 0, rimColor);
        if (!legacy) {
            box(faces, skin, rightArm, rightArmX, -10, -2, arm, 12, 4, 40, 32, uScale, vScale, 0.25f, rimColor);
            box(faces, skin, leftArm, -1, -10, -2, arm, 12, 4, 48, 48, uScale, vScale, 0.25f, rimColor);
        }

        box(faces, skin, head, -4, 0, -4, 8, 8, 8, 0, 0, uScale, vScale, 0, rimColor);
        box(faces, skin, head, -4, 0, -4, 8, 8, 8, 32, 0, uScale, vScale, 0.5f, rimColor);

        if (cape != null) {
            // Built "facing forward" and turned 180 degrees like vanilla, so the
            // outer cape art (u 1..11) ends up on the side away from the back.
            float swing = -(7f + (float) Math.sin(t * 1.3f) * 2.2f) * DEG;
            Transform capeTransform = new Transform(yaw, swing, (float) Math.PI, 0, 0, 24, -2, bob);
            box(faces, cape, capeTransform, -5, -16, 0, 10, 16, 1, 0, 0, 1 / 64f, 1 / 32f, 0, rimColor);
        }

        faces.sort(Comparator.comparingDouble(Face::depth));
        submit(renderer, minecraft, faces, feetX, feetY, scale);
    }

    /** The account's face (with hat layer) as a flat square, for avatar chips. */
    public static void face(Renderer2D renderer, float x, float y, float size) {
        Minecraft minecraft = Minecraft.getInstance();
        Identifier skin = skin(minecraft);
        if (skin == null) return;
        AbstractTexture texture = minecraft.getTextureManager().getTexture(skin);
        if (texture.getTextureView() == null || texture.getTexture() == null) return;
        boolean legacy = texture.getTexture().getHeight(0) * 2 <= texture.getTexture().getWidth(0);
        float vScale = 1f / (legacy ? 32f : 64f);
        GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        GpuTextureView view = texture.getTextureView();
        float inflate = size / 16f;
        for (int layer = 0; layer < 2; layer++) {
            float u0 = (layer == 0 ? 8 : 40) / 64f;
            float u1 = u0 + 8 / 64f;
            float v0 = 8 * vScale;
            float v1 = 16 * vScale;
            float pad = layer == 0 ? 0 : inflate * 0.5f;
            float x0 = x - pad, y0 = y - pad, x1 = x + size + pad, y1 = y + size + pad;
            renderer.submit(RenderPipelines.GUI_TEXTURED, TextureSetup.singleTexture(view, sampler),
                    x0, y0, x1 - x0, y1 - y0, (vertices, pose) -> {
                        vertices.addVertexWith2DPose(pose, x0, y0).setUv(u0, v0).setColor(0xFFFFFFFF);
                        vertices.addVertexWith2DPose(pose, x0, y1).setUv(u0, v1).setColor(0xFFFFFFFF);
                        vertices.addVertexWith2DPose(pose, x1, y1).setUv(u1, v1).setColor(0xFFFFFFFF);
                        vertices.addVertexWith2DPose(pose, x1, y0).setUv(u1, v0).setColor(0xFFFFFFFF);
                    });
        }
    }

    /** A cuboid's local rotation about its pivot, then the whole-model yaw and camera pitch. */
    private record Transform(float modelYaw, float rx, float ry, float rz,
                             float px, float py, float pz, float offsetY) {
        float[] apply(float x, float y, float z) {
            float[] p = {x, y, z};
            rotateX(p, rx);
            rotateY(p, ry);
            rotateZ(p, rz);
            p[0] += px;
            p[1] += py + offsetY;
            p[2] += pz;
            rotateY(p, modelYaw);
            rotateX(p, CAMERA_PITCH);
            return p;
        }

        float[] normal(float x, float y, float z) {
            float[] n = {x, y, z};
            rotateX(n, rx);
            rotateY(n, ry);
            rotateZ(n, rz);
            rotateY(n, modelYaw);
            rotateX(n, CAMERA_PITCH);
            return n;
        }
    }

    /**
     * Adds the visible faces of a cuboid. (x, y, z) is its minimum corner relative
     * to the transform pivot, in skin pixels with Y up and the front facing +Z.
     */
    private static void box(List<Face> faces, Identifier texture, Transform transform,
                            float x, float y, float z, float w, float h, float d,
                            int u, int v, float uScale, float vScale, float inflate, int rimColor) {
        float x0 = x - inflate, x1 = x + w + inflate;
        float y0 = y - inflate, y1 = y + h + inflate;
        float z0 = z - inflate, z1 = z + d + inflate;
        float bias = inflate > 0 ? 0.02f : 0;
        float du = d, wu = w, hu = h;

        // front (+Z)
        face(faces, texture, transform, 0, 0, 1,
                x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1,
                u + du, v + du, wu, hu, uScale, vScale, bias, rimColor);
        // back (-Z)
        face(faces, texture, transform, 0, 0, -1,
                x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0,
                u + 2 * du + wu, v + du, wu, hu, uScale, vScale, bias, rimColor);
        // right side of the character (-X)
        face(faces, texture, transform, -1, 0, 0,
                x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1,
                u, v + du, du, hu, uScale, vScale, bias, rimColor);
        // left side of the character (+X)
        face(faces, texture, transform, 1, 0, 0,
                x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0,
                u + du + wu, v + du, du, hu, uScale, vScale, bias, rimColor);
        // top (+Y)
        face(faces, texture, transform, 0, 1, 0,
                x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0,
                u + du, v, wu, du, uScale, vScale, bias, rimColor);
        // bottom (-Y)
        face(faces, texture, transform, 0, -1, 0,
                x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1,
                u + du + wu, v, wu, du, uScale, vScale, bias, rimColor);
    }

    private static void face(List<Face> faces, Identifier texture, Transform transform,
                             float nx, float ny, float nz,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz,
                             float u, float v, float w, float h, float uScale, float vScale,
                             float bias, int rimColor) {
        float[] n = transform.normal(nx, ny, nz);
        if (n[2] <= 0.002f) return;
        float[] a = transform.apply(ax, ay, az);
        float[] b = transform.apply(bx, by, bz);
        float[] c = transform.apply(cx, cy, cz);
        float[] d = transform.apply(dx, dy, dz);
        // Tiny inset keeps nearest sampling from bleeding into the neighbouring UV island.
        float inset = 0.015f;
        float u0 = (u + inset) * uScale, u1 = (u + w - inset) * uScale;
        float v0 = (v + inset) * vScale, v1 = (v + h - inset) * vScale;
        float depth = (a[2] + b[2] + c[2] + d[2]) * 0.25f + bias;
        faces.add(new Face(texture,
                new float[]{a[0], b[0], c[0], d[0]}, new float[]{a[1], b[1], c[1], d[1]},
                new float[]{u0, u0, u1, u1}, new float[]{v0, v1, v1, v0}, depth, light(n, rimColor)));
    }

    /** Soft key light plus a theme-coloured rim on faces turned toward the podium glow. */
    private static int light(float[] n, int rimColor) {
        float length = (float) Math.sqrt(LIGHT_X * LIGHT_X + LIGHT_Y * LIGHT_Y + LIGHT_Z * LIGHT_Z);
        float diffuse = Math.max(0, (n[0] * LIGHT_X + n[1] * LIGHT_Y + n[2] * LIGHT_Z) / length);
        float intensity = Math.min(1, 0.58f + 0.46f * diffuse);
        float rim = Math.max(0, n[0]) * 0.32f + Math.max(0, -n[1]) * 0.2f;
        int base = ObservatoryPalette.shade(0xFFFFFFFF, intensity);
        int rimTint = ObservatoryPalette.mix(0xFFFFFFFF, rimColor | 0xFF000000, 0.55f);
        return ObservatoryPalette.mix(base, ObservatoryPalette.shade(rimTint, intensity), Math.min(1, rim));
    }

    private static void submit(Renderer2D renderer, Minecraft minecraft, List<Face> faces,
                               float feetX, float feetY, float scale) {
        GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        // Pushes every vertex ~0.35 px away from its face centre to close hairline seams.
        float grow = renderer.pixelSize() * 0.35f;
        int start = 0;
        while (start < faces.size()) {
            Identifier texture = faces.get(start).texture();
            int end = start + 1;
            while (end < faces.size() && faces.get(end).texture().equals(texture)) end++;
            AbstractTexture loaded = minecraft.getTextureManager().getTexture(texture);
            GpuTextureView view = loaded.getTextureView();
            if (view == null) {
                start = end;
                continue;
            }
            List<Face> batch = faces.subList(start, end);
            float left = Float.MAX_VALUE, top = Float.MAX_VALUE, right = -Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
            float[][] sx = new float[batch.size()][4];
            float[][] sy = new float[batch.size()][4];
            for (int i = 0; i < batch.size(); i++) {
                Face face = batch.get(i);
                float cx = 0, cy = 0;
                for (int k = 0; k < 4; k++) {
                    sx[i][k] = feetX + face.xs()[k] * scale;
                    sy[i][k] = feetY - face.ys()[k] * scale;
                    cx += sx[i][k] * 0.25f;
                    cy += sy[i][k] * 0.25f;
                }
                for (int k = 0; k < 4; k++) {
                    float ox = sx[i][k] - cx, oy = sy[i][k] - cy;
                    float len = (float) Math.sqrt(ox * ox + oy * oy);
                    if (len > 0.0001f) {
                        sx[i][k] += ox / len * grow;
                        sy[i][k] += oy / len * grow;
                    }
                    left = Math.min(left, sx[i][k]);
                    right = Math.max(right, sx[i][k]);
                    top = Math.min(top, sy[i][k]);
                    bottom = Math.max(bottom, sy[i][k]);
                }
            }
            renderer.submit(RenderPipelines.GUI_TEXTURED, TextureSetup.singleTexture(view, sampler),
                    left, top, right - left, bottom - top, (vertices, pose) -> {
                        for (int i = 0; i < batch.size(); i++) {
                            Face face = batch.get(i);
                            for (int k = 0; k < 4; k++) {
                                vertices.addVertexWith2DPose(pose, sx[i][k], sy[i][k])
                                        .setUv(face.us()[k], face.vs()[k]).setColor(face.tint());
                            }
                        }
                    });
            start = end;
        }
    }

    private static Identifier skin(Minecraft minecraft) {
        User user = minecraft.getUser();
        if (user == null || user.getProfileId() == null) return null;
        UUID profileId = user.getProfileId();
        if (!profileId.equals(requestedProfile)) {
            requestedProfile = profileId;
            GameProfile profile = minecraft.getGameProfile();
            if (profile == null || !profileId.equals(profile.id())) {
                profile = new GameProfile(profileId, user.getName());
            }
            PlayerSkin fallback = DefaultPlayerSkin.get(profile);
            skinTexture = fallback.body().texturePath();
            model = fallback.model();
            final GameProfile lookup = profile;
            minecraft.getSkinManager().get(lookup).whenComplete((result, error) -> minecraft.execute(() -> {
                if (!profileId.equals(requestedProfile)) return;
                PlayerSkin skin = result != null ? result.orElse(null) : null;
                if (skin == null) skin = DefaultPlayerSkin.get(lookup);
                skinTexture = skin.body().texturePath();
                model = skin.model();
            }));
        }
        return skinTexture;
    }

    private static void rotateX(float[] p, float angle) {
        if (angle == 0) return;
        float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
        float y = p[1] * c - p[2] * s;
        float z = p[1] * s + p[2] * c;
        p[1] = y;
        p[2] = z;
    }

    private static void rotateY(float[] p, float angle) {
        if (angle == 0) return;
        float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
        float x = p[0] * c + p[2] * s;
        float z = -p[0] * s + p[2] * c;
        p[0] = x;
        p[2] = z;
    }

    private static void rotateZ(float[] p, float angle) {
        if (angle == 0) return;
        float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
        float x = p[0] * c - p[1] * s;
        float y = p[0] * s + p[1] * c;
        p[0] = x;
        p[1] = y;
    }
}
