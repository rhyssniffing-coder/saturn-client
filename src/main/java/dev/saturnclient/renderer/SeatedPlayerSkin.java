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

import java.util.UUID;

/**
 * Draws the active account's real Minecraft skin as a shaded, three-quarter
 * seated figure. The texture always comes from the vanilla SkinManager, so
 * custom, slim, and secure skins follow the signed-in profile automatically.
 */
public final class SeatedPlayerSkin {
    private static final int FRONT = 0xFFFFFFFF;
    private static final int SIDE = 0xFFB7B4D2;
    private static final int TOP = 0xFFFFEFE0;
    private static final int FAR = 0xFFA5A2C2;
    private static final int DEEP = 0xFF706E92;
    private static final int OUTLINE = 0xFF171529;

    private static UUID requestedProfile;
    private static Identifier skinTexture;
    private static PlayerModelType model = PlayerModelType.WIDE;

    private SeatedPlayerSkin() {
    }

    public static void render(Renderer2D renderer, float width, float height) {
        Minecraft minecraft = Minecraft.getInstance();
        User user = minecraft.getUser();
        if (user == null || user.getProfileId() == null) return;
        resolve(minecraft, user);
        if (skinTexture == null) return;

        AbstractTexture texture = minecraft.getTextureManager().getTexture(skinTexture);
        GpuTextureView view = texture.getTextureView();
        if (view == null || texture.getTexture() == null) return;
        GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        int textureWidth = Math.max(1, texture.getTexture().getWidth(0));
        int textureHeight = Math.max(1, texture.getTexture().getHeight(0));

        float unit = Math.max(3f, Math.min(width / 280f, height / 158f));
        float depthX = 3.2f * unit;
        float depthY = -1.8f * unit;
        float seatY = height * 0.705f;
        float x = width * 0.245f - 6f * unit;
        float headY = seatY - 34f * unit;
        float torsoY = headY + 9f * unit;
        float thighY = seatY - 8f * unit;

        renderer.sdf.roundedRect(x - 5 * unit, seatY + 8 * unit, 24 * unit, 4 * unit,
                2 * unit, 0x66202A3D);
        renderer.sdf.roundedRect(x + depthX, seatY + 3 * unit, 11 * unit, 3 * unit,
                1.5f * unit, 0x33171529);

        // Far leg: darker and slightly behind the near leg.
        leg(renderer, view, sampler, textureWidth, textureHeight, unit, depthX, depthY,
                x + 4.5f * unit, thighY + 1.2f * unit, 9.5f * unit, 4.5f * unit,
                x + 12.5f * unit, thighY + 4.5f * unit, 3.5f * unit, 8.5f * unit,
                true, FAR, DEEP);

        // Far arm sits behind the torso.
        arm(renderer, view, sampler, textureWidth, textureHeight, unit,
                x + 8f * unit, torsoY + 1.5f * unit,
                x + 10f * unit, torsoY + 8f * unit,
                x + 13.5f * unit, thighY + 3.2f * unit,
                true, FAR);

        // Torso, with a visible side and top face instead of a single flat patch.
        box(renderer, view, sampler, textureWidth, textureHeight,
                x, torsoY, 9f * unit, 12f * unit, depthX, depthY,
                20, 20, 8, 12, 28, 20, 4, 12, 20, 16, 8, 4,
                20, 36, 8, 12, 28, 36, 4, 12, 20, 32, 8, 4);

        // Head and secondary hat layer, also built as a cube.
        box(renderer, view, sampler, textureWidth, textureHeight,
                x + unit, headY, 8f * unit, 8f * unit, depthX, depthY,
                8, 8, 8, 8, 0, 8, 8, 8, 8, 0, 8, 8,
                40, 8, 8, 8, 32, 8, 8, 8, 40, 0, 8, 8);

        // Near leg is fully lit and overlaps the torso.
        leg(renderer, view, sampler, textureWidth, textureHeight, unit, depthX, depthY,
                x + 0.5f * unit, thighY, 10f * unit, 5f * unit,
                x + 9.5f * unit, thighY + 4.2f * unit, 4f * unit, 9.5f * unit,
                false, FRONT, SIDE);

        // Near arm bends forward so the hand rests naturally on the thigh.
        arm(renderer, view, sampler, textureWidth, textureHeight, unit,
                x + 1.5f * unit, torsoY + 1.5f * unit,
                x - 0.5f * unit, torsoY + 8f * unit,
                x + 4f * unit, thighY + 3.2f * unit,
                false, FRONT);
    }

    private static void resolve(Minecraft minecraft, User user) {
        UUID profileId = user.getProfileId();
        if (profileId.equals(requestedProfile)) return;
        requestedProfile = profileId;

        GameProfile profile = minecraft.getGameProfile();
        if (profile == null || !profileId.equals(profile.id())) {
            profile = new GameProfile(profileId, user.getName());
        }
        PlayerSkin fallback = DefaultPlayerSkin.get(profile);
        skinTexture = fallback.body().texturePath();
        model = fallback.model();

        final GameProfile lookupProfile = profile;
        minecraft.getSkinManager().get(lookupProfile).whenComplete((result, error) -> minecraft.execute(() -> {
            if (!profileId.equals(requestedProfile)) return;
            PlayerSkin skin = result != null ? result.orElse(null) : null;
            if (skin == null) skin = DefaultPlayerSkin.get(lookupProfile);
            skinTexture = skin.body().texturePath();
            model = skin.model();
        }));
    }

    private static void box(Renderer2D renderer, GpuTextureView view, GpuSampler sampler,
                            int textureWidth, int textureHeight,
                            float x, float y, float w, float h, float dx, float dy,
                            int frontX, int frontY, int frontW, int frontH,
                            int sideX, int sideY, int sideW, int sideH,
                            int topX, int topY, int topW, int topH,
                            int frontOverlayX, int frontOverlayY, int frontOverlayW, int frontOverlayH,
                            int sideOverlayX, int sideOverlayY, int sideOverlayW, int sideOverlayH,
                            int topOverlayX, int topOverlayY, int topOverlayW, int topOverlayH) {
        colorQuad(renderer, x - 0.4f, y - 0.4f, x + w + dx + 0.4f, y + h + 0.4f, OUTLINE);

        skinQuad(renderer, view, sampler, textureWidth, textureHeight,
                x + w, y, x + w + dx, y + dy, x + w + dx, y + h + dy, x + w, y + h,
                sideX, sideY, sideW, sideH, SIDE);
        skinQuad(renderer, view, sampler, textureWidth, textureHeight,
                x, y, x + dx, y + dy, x + w + dx, y + dy, x + w, y,
                topX, topY, topW, topH, TOP);
        skinQuad(renderer, view, sampler, textureWidth, textureHeight,
                x, y, x, y + h, x + w, y + h, x + w, y,
                frontX, frontY, frontW, frontH, FRONT);

        skinQuad(renderer, view, sampler, textureWidth, textureHeight,
                x + w, y, x + w + dx, y + dy, x + w + dx, y + h + dy, x + w, y + h,
                sideOverlayX, sideOverlayY, sideOverlayW, sideOverlayH, SIDE);
        skinQuad(renderer, view, sampler, textureWidth, textureHeight,
                x, y, x + dx, y + dy, x + w + dx, y + dy, x + w, y,
                topOverlayX, topOverlayY, topOverlayW, topOverlayH, TOP);
        skinQuad(renderer, view, sampler, textureWidth, textureHeight,
                x, y, x, y + h, x + w, y + h, x + w, y,
                frontOverlayX, frontOverlayY, frontOverlayW, frontOverlayH, FRONT);
    }

    private static void leg(Renderer2D renderer, GpuTextureView view, GpuSampler sampler,
                            int textureWidth, int textureHeight, float unit, float dx, float dy,
                            float thighX, float thighY, float thighW, float thighH,
                            float shinX, float shinY, float shinW, float shinH,
                            boolean far, int frontTint, int sideTint) {
        int frontX = far ? 4 : 4;
        int frontY = far ? leftLegY() : 20;
        int sideX = far ? 0 : 0;
        int sideY = far ? leftLegY() : 20;
        int topY = far ? leftLegY() - 4 : 16;

        colorQuad(renderer, thighX - 0.4f, thighY + dy - 0.4f,
                thighX + thighW + dx + 0.4f, thighY + thighH + 0.4f, OUTLINE);
        colorQuad(renderer, shinX - 0.4f, shinY - 0.4f,
                shinX + shinW + dx + 0.4f, shinY + shinH + 0.4f, OUTLINE);

        // Thigh: top face, front face, and rounded knee cap.
        skinQuad(renderer, view, sampler, textureWidth, textureHeight,
                thighX, thighY, thighX + dx, thighY + dy,
                thighX + thighW + dx, thighY + dy, thighX + thighW, thighY,
                4, topY, 8, 4, TOP);
        skinQuad(renderer, view, sampler, textureWidth, textureHeight,
                thighX, thighY, thighX, thighY + thighH,
                thighX + thighW, thighY + thighH, thighX + thighW, thighY,
                frontX, frontY, 4, 12, frontTint);
        skinQuad(renderer, view, sampler, textureWidth, textureHeight,
                thighX + thighW, thighY, thighX + thighW + dx, thighY + dy,
                thighX + thighW + dx, thighY + thighH + dy, thighX + thighW, thighY + thighH,
                sideX, sideY, 4, 12, sideTint);

        // Shin: front and outer side plane, plus a simple shoe silhouette.
        skinQuad(renderer, view, sampler, textureWidth, textureHeight,
                shinX, shinY, shinX, shinY + shinH,
                shinX + shinW, shinY + shinH, shinX + shinW, shinY,
                frontX, frontY, 4, 12, frontTint);
        skinQuad(renderer, view, sampler, textureWidth, textureHeight,
                shinX + shinW, shinY, shinX + shinW + dx, shinY + dy,
                shinX + shinW + dx, shinY + shinH + dy, shinX + shinW, shinY + shinH,
                sideX, sideY, 4, 12, sideTint);
        renderer.sdf.roundedRect(shinX - 0.6f * unit, shinY + shinH - 1f * unit,
                shinW + 2.6f * unit, 3.4f * unit, 1.4f * unit,
                far ? 0xFF28253F : 0xFF37324E);
    }

    private static void arm(Renderer2D renderer, GpuTextureView view, GpuSampler sampler,
                            int textureWidth, int textureHeight, float unit,
                            float shoulderX, float shoulderY, float elbowX, float elbowY,
                            float handX, float handY, boolean far, int tint) {
        int armX = far ? leftArmX() : 44;
        int armY = far ? leftArmY() : 20;
        int outerX = far ? 32 : 40;
        int outerY = far ? leftArmY() : 20;
        int armPixels = model == PlayerModelType.SLIM ? 3 : 4;
        float thickness = armPixels * unit;

        segment(renderer, shoulderX, shoulderY, elbowX, elbowY,
                thickness + 0.5f * unit, OUTLINE);
        segment(renderer, elbowX, elbowY, handX, handY,
                thickness + 0.5f * unit, OUTLINE);

        skinSegment(renderer, view, sampler, textureWidth, textureHeight,
                shoulderX, shoulderY, elbowX, elbowY, thickness,
                armX, armY, armPixels, 12, tint);
        skinSegment(renderer, view, sampler, textureWidth, textureHeight,
                elbowX, elbowY, handX, handY, thickness,
                outerX, outerY, armPixels, 12, shade(tint, 0.82f));

        renderer.sdf.circle(handX, handY, thickness * 0.55f,
                far ? 0xFFC7C3DC : 0xFFF1E4D8);
    }

    private static void skinSegment(Renderer2D renderer, GpuTextureView view, GpuSampler sampler,
                                    int textureWidth, int textureHeight,
                                    float x0, float y0, float x1, float y1, float thickness,
                                    int sourceX, int sourceY, int sourceW, int sourceH, int tint) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float length = Math.max(0.001f, (float) Math.sqrt(dx * dx + dy * dy));
        float px = -dy / length * thickness * 0.5f;
        float py = dx / length * thickness * 0.5f;
        skinQuad(renderer, view, sampler, textureWidth, textureHeight,
                x0 - px, y0 - py, x0 + px, y0 + py,
                x1 + px, y1 + py, x1 - px, y1 - py,
                sourceX, sourceY, sourceW, sourceH, tint);
    }

    private static void segment(Renderer2D renderer, float x0, float y0, float x1, float y1,
                                float thickness, int color) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float length = Math.max(0.001f, (float) Math.sqrt(dx * dx + dy * dy));
        float px = -dy / length * thickness * 0.5f;
        float py = dx / length * thickness * 0.5f;
        colorQuad(renderer,
                Math.min(Math.min(x0 - px, x0 + px), Math.min(x1 - px, x1 + px)),
                Math.min(Math.min(y0 - py, y0 + py), Math.min(y1 - py, y1 + py)),
                Math.max(Math.max(x0 - px, x0 + px), Math.max(x1 - px, x1 + px)),
                Math.max(Math.max(y0 - py, y0 + py), Math.max(y1 - py, y1 + py)),
                color,
                x0 - px, y0 - py, x0 + px, y0 + py,
                x1 + px, y1 + py, x1 - px, y1 - py);
    }

    private static void skinQuad(Renderer2D renderer, GpuTextureView view, GpuSampler sampler,
                                 int textureWidth, int textureHeight,
                                 float x0, float y0, float x1, float y1,
                                 float x2, float y2, float x3, float y3,
                                 int sourceX, int sourceY, int sourceW, int sourceH, int tint) {
        float u0 = sourceX / (float) textureWidth;
        float u1 = (sourceX + sourceW) / (float) textureWidth;
        int mappedY = mapLegacyY(sourceY, textureHeight);
        float v0 = mappedY / (float) textureHeight;
        float v1 = (mappedY + sourceH) / (float) textureHeight;
        texturedQuad(renderer, view, sampler,
                Math.min(Math.min(x0, x1), Math.min(x2, x3)),
                Math.min(Math.min(y0, y1), Math.min(y2, y3)),
                Math.max(Math.max(x0, x1), Math.max(x2, x3)),
                Math.max(Math.max(y0, y1), Math.max(y2, y3)),
                x0, y0, x1, y1, x2, y2, x3, y3,
                u0, v0, u0, v1, u1, v1, u1, v0, tint);
    }

    private static void texturedQuad(Renderer2D renderer, GpuTextureView view, GpuSampler sampler,
                                     float left, float top, float right, float bottom,
                                     float x0, float y0, float x1, float y1,
                                     float x2, float y2, float x3, float y3,
                                     float u0, float v0, float u1, float v1,
                                     float u2, float v2, float u3, float v3, int tint) {
        renderer.submit(RenderPipelines.GUI_TEXTURED, TextureSetup.singleTexture(view, sampler),
                left, top, right - left, bottom - top, (vertices, pose) -> {
                    vertices.addVertexWith2DPose(pose, x0, y0).setUv(u0, v0).setColor(tint);
                    vertices.addVertexWith2DPose(pose, x1, y1).setUv(u1, v1).setColor(tint);
                    vertices.addVertexWith2DPose(pose, x2, y2).setUv(u2, v2).setColor(tint);
                    vertices.addVertexWith2DPose(pose, x3, y3).setUv(u3, v3).setColor(tint);
                });
    }

    private static void colorQuad(Renderer2D renderer, float left, float top, float right, float bottom,
                                  int color) {
        colorQuad(renderer, left, top, right, bottom, color,
                left, top, left, bottom, right, bottom, right, top);
    }

    private static void colorQuad(Renderer2D renderer, float left, float top, float right, float bottom,
                                  int color,
                                  float x0, float y0, float x1, float y1,
                                  float x2, float y2, float x3, float y3) {
        renderer.submit(RenderPipelines.GUI, TextureSetup.noTexture(),
                left, top, right - left, bottom - top, (vertices, pose) -> {
                    vertices.addVertexWith2DPose(pose, x0, y0).setColor(color);
                    vertices.addVertexWith2DPose(pose, x1, y1).setColor(color);
                    vertices.addVertexWith2DPose(pose, x2, y2).setColor(color);
                    vertices.addVertexWith2DPose(pose, x3, y3).setColor(color);
                });
    }

    private static int shade(int color, float amount) {
        int a = color >>> 24;
        int r = Math.round(((color >> 16) & 0xFF) * amount);
        int g = Math.round(((color >> 8) & 0xFF) * amount);
        int b = Math.round((color & 0xFF) * amount);
        return (a << 24) | (Math.min(255, r) << 16) | (Math.min(255, g) << 8) | Math.min(255, b);
    }

    private static int mapLegacyY(int y, int textureHeight) {
        return textureHeight <= 32 && y >= 32 ? y - 32 : y;
    }

    private static int leftArmX() {
        return 36;
    }

    private static int leftArmY() {
        return 52;
    }

    private static int leftLegY() {
        return 52;
    }
}
