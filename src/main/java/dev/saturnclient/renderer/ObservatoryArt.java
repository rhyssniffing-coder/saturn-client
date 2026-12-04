package dev.saturnclient.renderer;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;

import dev.saturnclient.SaturnClient;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Optional character artwork for the Observatory menu. Users drop their own
 * transparent PNGs into {@code <gameDir>/Saturn Client/menu/characters/}; no
 * artwork ships with the client. The image is blended into the sky with soft,
 * per-vertex faded edges and a light theme tint so it sits inside the scene
 * instead of looking pasted on top of it.
 */
public final class ObservatoryArt {
    private static final Logger LOGGER = LoggerFactory.getLogger("Saturn Client/MenuArt");
    private static final Identifier ID = SaturnClient.id("menu/character_art");
    private static final long MAX_BYTES = 24L * 1024 * 1024;
    private static final int GRID = 10;

    private static List<Path> files = List.of();
    private static int index;
    private static boolean scanned;
    private static boolean loaded;
    private static int width;
    private static int height;
    private static String loadedName = "";

    private ObservatoryArt() {
    }

    public static Path folder() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("Saturn Client").resolve("menu").resolve("characters");
    }

    /** True once a PNG has been found and uploaded. */
    public static boolean ready() {
        ensureLoaded();
        return loaded;
    }

    public static int count() {
        ensureScanned();
        return files.size();
    }

    public static String name() {
        return loadedName;
    }

    /** Re-scans the folder and loads the first image again. */
    public static void reload() {
        scanned = false;
        index = 0;
        release();
        ensureLoaded();
    }

    /** Shows the next PNG in the folder, wrapping around. */
    public static void next() {
        ensureScanned();
        if (files.isEmpty()) return;
        index = (index + 1) % files.size();
        release();
        ensureLoaded();
    }

    /**
     * Draws the art with its bottom edge at {@code bottom}, horizontally centred
     * on {@code centerX}, at most {@code maxHeight} tall. {@code fadeBottom} is the
     * fraction of the image height that fades into the ground.
     */
    public static void render(Renderer2D renderer, float centerX, float bottom, float maxHeight, float maxWidth,
                              float opacity, int tint) {
        if (!ready() || opacity <= 0.003f) return;
        AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(ID);
        if (texture.getTextureView() == null) return;
        float aspect = width / (float) Math.max(1, height);
        float h = maxHeight;
        float w = h * aspect;
        if (w > maxWidth) {
            w = maxWidth;
            h = w / aspect;
        }
        float x0 = centerX - w / 2;
        float y0 = bottom - h;
        float cellW = w / GRID;
        float cellH = h / GRID;
        int[][] colors = new int[GRID + 1][GRID + 1];
        for (int gy = 0; gy <= GRID; gy++) {
            for (int gx = 0; gx <= GRID; gx++) {
                float fx = gx / (float) GRID;
                float fy = gy / (float) GRID;
                // Soft side edges, a gentle top fade and a long fade into the horizon.
                float side = smooth(Math.min(fx, 1 - fx) / 0.16f);
                float top = smooth(fy / 0.08f);
                float ground = smooth((1 - fy) / 0.30f);
                float alpha = opacity * side * top * ground;
                colors[gy][gx] = ObservatoryPalette.alpha(tint, alpha);
            }
        }
        var setup = TextureSetup.singleTexture(texture.getTextureView(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
        renderer.submit(RenderPipelines.GUI_TEXTURED, setup, x0, y0, w, h, (vertices, pose) -> {
            for (int gy = 0; gy < GRID; gy++) {
                for (int gx = 0; gx < GRID; gx++) {
                    float ax = x0 + gx * cellW, ay = y0 + gy * cellH;
                    float bx = ax + cellW, by = ay + cellH;
                    float u0 = gx / (float) GRID, u1 = (gx + 1) / (float) GRID;
                    float v0 = gy / (float) GRID, v1 = (gy + 1) / (float) GRID;
                    vertices.addVertexWith2DPose(pose, ax, ay).setUv(u0, v0).setColor(colors[gy][gx]);
                    vertices.addVertexWith2DPose(pose, ax, by).setUv(u0, v1).setColor(colors[gy + 1][gx]);
                    vertices.addVertexWith2DPose(pose, bx, by).setUv(u1, v1).setColor(colors[gy + 1][gx + 1]);
                    vertices.addVertexWith2DPose(pose, bx, ay).setUv(u1, v0).setColor(colors[gy][gx + 1]);
                }
            }
        });
    }

    private static float smooth(float value) {
        float t = Math.clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static void ensureScanned() {
        if (scanned) return;
        scanned = true;
        Path folder = folder();
        List<Path> found = new ArrayList<>();
        try {
            Files.createDirectories(folder);
            try (Stream<Path> stream = Files.list(folder)) {
                stream.filter(path -> Files.isRegularFile(path)
                                && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png"))
                        .sorted()
                        .forEach(found::add);
            }
        } catch (IOException | RuntimeException error) {
            LOGGER.debug("Could not scan {}", folder, error);
        }
        files = List.copyOf(found);
        if (index >= files.size()) index = 0;
    }

    private static void ensureLoaded() {
        ensureScanned();
        if (loaded || files.isEmpty()) return;
        Path file = files.get(index);
        try {
            if (Files.size(file) > MAX_BYTES) {
                LOGGER.warn("Skipping menu art {}: larger than 24 MiB", file.getFileName());
                return;
            }
            NativeImage image;
            try (InputStream input = Files.newInputStream(file)) {
                image = NativeImage.read(input);
            }
            width = image.getWidth();
            height = image.getHeight();
            Minecraft.getInstance().getTextureManager().register(ID, new DynamicTexture(ID::toString, image) {
                {
                    sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
                }
            });
            loaded = true;
            loadedName = file.getFileName().toString();
        } catch (IOException | RuntimeException error) {
            LOGGER.warn("Could not load menu art {}", file.getFileName(), error);
            // Avoid retrying a broken file every frame.
            List<Path> remaining = new ArrayList<>(files);
            remaining.remove(file);
            files = List.copyOf(remaining);
            if (index >= files.size()) index = 0;
        }
    }

    private static void release() {
        if (loaded) {
            Minecraft.getInstance().getTextureManager().release(ID);
        }
        loaded = false;
        loadedName = "";
    }
}
