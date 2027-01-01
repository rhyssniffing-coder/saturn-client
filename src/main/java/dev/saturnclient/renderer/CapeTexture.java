package dev.saturnclient.renderer;

import dev.saturnclient.SaturnClient;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.util.ARGB;

public final class CapeTexture {
    public static final int FULL_BRIGHT = 0xF000F0;

    private static final int SCALE = 12;
    private static final int WIDTH = 64 * SCALE;
    private static final int HEIGHT = 32 * SCALE;
    private static final int PAINT_SCALE = 32;
    private static final int PAINT_WIDTH = 64 * PAINT_SCALE;
    private static final int PAINT_HEIGHT = 32 * PAINT_SCALE;
    private static final int MIP_LEVELS = 6;
    private static final int TEXTURE_USAGE = 5;
    private static final int GLOW_RADIUS = PAINT_SCALE;
    private static final int GLOW_PADDING = GLOW_RADIUS * 3;
    private static final int RIM_RADIUS = PAINT_SCALE / 6;
    private static final float GLOW_STRENGTH = 1.3f;
    private static final String LOGO = "icons/saturn-logo.png";
    private static final float LOGO_CANVAS_SIZE = 1024f;
    private static final int LOGO_X = 92;
    private static final int LOGO_Y = 253;
    private static final int LOGO_WIDTH = 840;
    private static final int LOGO_HEIGHT = 518;
    private static final float LOGO_FILL = 0.78f;
    private static final Map<Theme, ClientAsset.Texture> TEXTURES = new EnumMap<>(Theme.class);
    private static final Map<String, ClientAsset.Texture> IMAGES = new HashMap<>();
    private static final Map<String, Clip> CLIPS = new HashMap<>();
    private static final int FACE_WIDTH = 10 * SCALE;
    private static final int FACE_HEIGHT = 16 * SCALE;
    private static final int CLIP_BACKGROUND = 0xFF1A1A1A;

    private CapeTexture() {
    }

    /** Colors of the own theme that are on its cape, the ones wanted now, and since when. */
    private static long paintedLook, wantedLook, wantedAt;

    public static ClientAsset.Texture texture(Theme theme) {
        if (theme == Theme.CUSTOM) {
            long look = (theme.primary * 31L + theme.secondary) * 31L + theme.header, now = System.nanoTime();
            if (look != wantedLook) {
                wantedLook = look;
                wantedAt = now;
            }
            // Painting a cape takes a moment, so it waits until the colors stay the same.
            if (look != paintedLook && (!TEXTURES.containsKey(theme) || now - wantedAt > 600_000_000L)) {
                paintedLook = look;
                TEXTURES.remove(theme);
            }
        }
        return TEXTURES.computeIfAbsent(theme, CapeTexture::create);
    }

    public static ClientAsset.Texture image(String name) {
        return IMAGES.computeIfAbsent(name, CapeTexture::load);
    }

    private static final String OWN_FILE = "cape.png";
    private static final long OWN_CHECK_NANOS = 2_000_000_000L;
    private static final int OWN_LIMIT = 2048;
    private static ClientAsset.Texture own;
    private static long ownModified = -1, ownChecked;

    /** The player's own picture from the Saturn Client folder, loaded again when the file changes, or null. */
    public static ClientAsset.Texture own() {
        long now = System.nanoTime();
        if (ownModified != -1 && now - ownChecked < OWN_CHECK_NANOS) return own;
        ownChecked = now;
        var file = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("Saturn Client").resolve(OWN_FILE);
        long modified = 0;
        try {
            if (java.nio.file.Files.isRegularFile(file)) modified = java.nio.file.Files.getLastModifiedTime(file).toMillis();
            if (modified == ownModified) return own;
            ownModified = modified;
            own = null;
            if (modified == 0) return null;
            try (var input = java.nio.file.Files.newInputStream(file); var picture = NativeImage.read(input)) {
                if (picture.getWidth() > OWN_LIMIT || picture.getHeight() > OWN_LIMIT) throw new IOException("Picture is larger than " + OWN_LIMIT);
                own = register(SaturnClient.id("cape/own"), ownCape(picture));
            }
        } catch (IOException | RuntimeException error) {
            org.slf4j.LoggerFactory.getLogger(CapeTexture.class).warn("Could not use {} as a cape: {}", file, error.toString());
        }
        return own;
    }

    /** A picture twice as wide as high already is a cape texture; any other one is cropped onto the back of the cape. */
    private static NativeImage ownCape(NativeImage picture) {
        int width = picture.getWidth(), height = picture.getHeight();
        boolean layout = width == height * 2 && width >= 64;
        var cape = new NativeImage(WIDTH, HEIGHT, false);
        if (layout) {
            for (int y = 0; y < HEIGHT; y++) {
                for (int x = 0; x < WIDTH; x++) cape.setPixel(x, y, picture.getPixel(x * width / WIDTH, y * height / HEIGHT));
            }
            return cape;
        }
        float fit = Math.min(width / (float) FACE_WIDTH, height / (float) FACE_HEIGHT);
        float left = (width - FACE_WIDTH * fit) / 2, top = (height - FACE_HEIGHT * fit) / 2;
        cape.fillRect(0, 0, WIDTH, HEIGHT, ARGB.opaque(picture.getPixel((int) left, (int) top)));
        for (int y = 0; y < FACE_HEIGHT; y++) {
            for (int x = 0; x < FACE_WIDTH; x++) {
                int color = ARGB.opaque(picture.getPixel(Math.min(width - 1, (int) (left + (x + 0.5f) * fit)),
                        Math.min(height - 1, (int) (top + (y + 0.5f) * fit))));
                cape.setPixel(SCALE + x, SCALE + y, color);
                // The side facing your back, as on the other capes.
                cape.setPixel(12 * SCALE + x, SCALE + y, color);
            }
        }
        return cape;
    }

    public static ClientAsset.Texture clip(String name, int columns, int frames, long frameNanos) {
        Clip clip = CLIPS.computeIfAbsent(name, key -> loadClip(key, columns, frames));
        clip.show(System.nanoTime() % (frameNanos * frames) / (double) frameNanos);
        return clip.asset;
    }

    public static boolean owns(Identifier texture) {
        return texture != null && texture.getNamespace().equals(SaturnClient.id("cape").getNamespace());
    }

    private static ClientAsset.Texture create(Theme theme) {
        int[] pixels = paint(theme, logoPixels());
        Identifier id = SaturnClient.id("cape/" + theme.name().toLowerCase(Locale.ROOT));
        Minecraft.getInstance().getTextureManager().register(id, new MippedTexture(id, pixels, PAINT_WIDTH, PAINT_HEIGHT));
        return new ClientAsset.ResourceTexture(id, id);
    }

    private static Logo logoPixels() {
        try (var input = Minecraft.getInstance().getResourceManager().open(SaturnClient.id(LOGO));
             var image = NativeImage.read(input)) {
            return new Logo(image.getPixels(), image.getWidth(), image.getHeight());
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static ClientAsset.Texture load(String name) {
        Identifier id = SaturnClient.id("cape/" + name);
        try (var input = Minecraft.getInstance().getResourceManager().open(SaturnClient.id("cape/" + name + ".png"))) {
            return register(id, NativeImage.read(input));
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static Clip loadClip(String name, int columns, int frames) {
        Identifier id = SaturnClient.id("cape/" + name);
        try (var input = Minecraft.getInstance().getResourceManager().open(SaturnClient.id("cape/" + name + ".png"))) {
            NativeImage sheet = NativeImage.read(input);
            var image = new NativeImage(WIDTH, HEIGHT, false);
            image.fillRect(0, 0, WIDTH, HEIGHT, CLIP_BACKGROUND);
            ClientAsset.Texture asset = register(id, image);
            var texture = (DynamicTexture) Minecraft.getInstance().getTextureManager().getTexture(id);
            return new Clip(asset, texture, sheet, columns, frames);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static ClientAsset.Texture register(Identifier id, NativeImage image) {
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(id::toString, image) {
            {
                sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            }
        });
        return new ClientAsset.ResourceTexture(id, id);
    }

    static int[] paint(Theme theme, Logo logo) {
        int[] pixels = new int[PAINT_WIDTH * PAINT_HEIGHT];
        Arrays.fill(pixels, theme.header);
        paintFace(pixels, 1, 1, 10, 16, theme, logo);
        for (int y = 0; y < 16 * PAINT_SCALE; y++) {
            int row = (y + PAINT_SCALE) * PAINT_WIDTH;
            System.arraycopy(pixels, row + PAINT_SCALE, pixels, row + 12 * PAINT_SCALE, 10 * PAINT_SCALE);
        }
        return pixels;
    }

    private static void paintFace(int[] pixels, int faceX, int faceY, int faceWidth, int faceHeight,
                                  Theme theme, Logo logo) {
        int width = faceWidth * PAINT_SCALE;
        int height = faceHeight * PAINT_SCALE;
        float[] mark = new float[width * height];
        float logoWidth = width * LOGO_FILL;
        float logoHeight = logoWidth * LOGO_HEIGHT / LOGO_WIDTH;
        drawLogo(mark, width, height, logo, (width - logoWidth) / 2, (height - logoHeight) / 2, logoWidth, logoHeight);
        int paddedWidth = width + GLOW_PADDING * 2;
        int paddedHeight = height + GLOW_PADDING * 2;
        float[] outside = new float[paddedWidth * paddedHeight];
        Arrays.fill(outside, 1);
        for (int y = 0; y < height; y++) {
            Arrays.fill(outside, GLOW_PADDING + (y + GLOW_PADDING) * paddedWidth,
                    GLOW_PADDING + width + (y + GLOW_PADDING) * paddedWidth, 0);
        }
        float[] glow = blur(outside, paddedWidth, paddedHeight, GLOW_RADIUS);
        float[] line = blur(outside, paddedWidth, paddedHeight, RIM_RADIUS);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int padded = x + GLOW_PADDING + (y + GLOW_PADDING) * paddedWidth;
                float rim = Math.clamp((line[padded] - 0.14f) / 0.1f, 0, 1);
                float accent = Math.min(1, Math.max(rim, glow[padded] * GLOW_STRENGTH));
                int wave = ThemeColors.wave(theme.primary, theme.secondary, x * 80f / width, 0);
                int base = ARGB.opaque(ARGB.srgbLerp(accent, theme.header, wave));
                int color = ARGB.opaque(ARGB.srgbLerp(mark[x + y * width], base, wave));
                pixels[(faceX * PAINT_SCALE + x) + (faceY * PAINT_SCALE + y) * PAINT_WIDTH] = color;
            }
        }
    }

    private static void drawLogo(float[] mask, int width, int height, Logo logo, float left, float top,
                                 float logoWidth, float logoHeight) {
        float step = LOGO_WIDTH / logoWidth;
        float scaleX = logo.width() / LOGO_CANVAS_SIZE;
        float scaleY = logo.height() / LOGO_CANVAS_SIZE;
        int endX = Math.min(width, (int) Math.ceil(left + logoWidth));
        int endY = Math.min(height, (int) Math.ceil(top + logoHeight));
        for (int y = Math.max(0, (int) top); y < endY; y++) {
            for (int x = Math.max(0, (int) left); x < endX; x++) {
                float sourceX = (LOGO_X + (x - left) * step) * scaleX;
                float sourceY = (LOGO_Y + (y - top) * step) * scaleY;
                mask[x + y * width] = logoCoverage(logo, sourceX, sourceY, step * scaleX, step * scaleY);
            }
        }
    }

    private static float logoCoverage(Logo logo, float x, float y, float width, float height) {
        int imageWidth = logo.width();
        int imageHeight = logo.height();
        int startX = Math.max(0, (int) x);
        int startY = Math.max(0, (int) y);
        int endX = Math.min(imageWidth, (int) Math.ceil(x + width));
        int endY = Math.min(imageHeight, (int) Math.ceil(y + height));
        int[] pixels = logo.pixels();
        float sum = 0;
        int count = 0;
        for (int row = startY; row < endY; row++) {
            for (int column = startX; column < endX; column++) {
                sum += (pixels[column + row * imageWidth] >>> 24) / 255f;
                count++;
            }
        }
        return count == 0 ? 0 : sum / count;
    }

    private static float[] blur(float[] source, int width, int height, int radius) {
        float[] current = source.clone();
        for (int pass = 0; pass < 3; pass++) {
            float[] next = new float[current.length];
            for (int y = 0; y < height; y++) {
                blurLine(current, next, y * width, 1, width, radius);
            }
            current = new float[next.length];
            for (int x = 0; x < width; x++) {
                blurLine(next, current, x, width, height, radius);
            }
        }
        return current;
    }

    private static void blurLine(float[] source, float[] target, int start, int stride, int length, int radius) {
        double sum = 0;
        for (int offset = -radius; offset <= radius; offset++) {
            sum += source[start + Math.clamp(offset, 0, length - 1) * stride];
        }
        for (int index = 0; index < length; index++) {
            target[start + index * stride] = (float) (sum / (radius * 2 + 1));
            sum += source[start + Math.min(index + radius + 1, length - 1) * stride]
                    - source[start + Math.max(index - radius, 0) * stride];
        }
    }

    private static int[] halve(int[] pixels, int width, int height) {
        int[] half = new int[width / 2 * (height / 2)];
        for (int y = 0; y < height / 2; y++) {
            for (int x = 0; x < width / 2; x++) {
                int first = x * 2 + y * 2 * width;
                int[] corners = {pixels[first], pixels[first + 1], pixels[first + width], pixels[first + width + 1]};
                int color = 0;
                for (int shift = 0; shift < 32; shift += 8) {
                    int sum = 2;
                    for (int corner : corners) sum += corner >>> shift & 255;
                    color |= (sum / 4) << shift;
                }
                half[x + y * (width / 2)] = color;
            }
        }
        return half;
    }

    private record Logo(int[] pixels, int width, int height) { }

    private static final class MippedTexture extends AbstractTexture {
        private MippedTexture(Identifier id, int[] pixels, int width, int height) {
            var device = RenderSystem.getDevice();
            texture = device.createTexture(id::toString, TEXTURE_USAGE, GpuFormat.RGBA8_UNORM, width, height, 1, MIP_LEVELS);
            textureView = device.createTextureView(texture);
            sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR, true);
            var encoder = device.createCommandEncoder();
            for (int level = 0; level < MIP_LEVELS; level++) {
                try (var image = new NativeImage(width, height, false)) {
                    for (int y = 0; y < height; y++) {
                        for (int x = 0; x < width; x++) {
                            image.setPixel(x, y, pixels[x + y * width]);
                        }
                    }
                    encoder.writeToTexture(texture, image, level, 0, 0, 0);
                }
                pixels = halve(pixels, width, height);
                width /= 2;
                height /= 2;
            }
        }
    }

    private static final class Clip {
        private static final int BLEND_STEPS = 32;
        private final ClientAsset.Texture asset;
        private final DynamicTexture texture;
        private final int[] sheet;
        private final int sheetWidth;
        private final int columns;
        private final int frames;
        private int shown = -1;

        private Clip(ClientAsset.Texture asset, DynamicTexture texture, NativeImage sheet, int columns, int frames) {
            this.asset = asset;
            this.texture = texture;
            this.sheet = sheet.getPixels();
            this.sheetWidth = sheet.getWidth();
            this.columns = columns;
            this.frames = frames;
            sheet.close();
        }

        private void show(double position) {
            int frame = (int) position % frames;
            int mix = (int) ((position - Math.floor(position)) * BLEND_STEPS);
            int key = frame * BLEND_STEPS + mix;
            if (key == shown) return;
            shown = key;
            int next = (frame + 1) % frames;
            int fromX = frame % columns * FACE_WIDTH;
            int fromY = frame / columns * FACE_HEIGHT;
            int toX = next % columns * FACE_WIDTH;
            int toY = next / columns * FACE_HEIGHT;
            NativeImage target = texture.getPixels();
            for (int y = 0; y < FACE_HEIGHT; y++) {
                int fromRow = (fromY + y) * sheetWidth + fromX;
                int toRow = (toY + y) * sheetWidth + toX;
                for (int x = 0; x < FACE_WIDTH; x++) {
                    int color = blend(sheet[fromRow + x], sheet[toRow + x], mix);
                    target.setPixel(SCALE + x, SCALE + y, color);
                    target.setPixel(12 * SCALE + x, SCALE + y, color);
                }
            }
            texture.upload();
        }

        private static int blend(int from, int to, int mix) {
            int keep = BLEND_STEPS - mix;
            int result = 0;
            for (int shift = 0; shift < 32; shift += 8) {
                int channel = ((from >>> shift & 0xFF) * keep + (to >>> shift & 0xFF) * mix) / BLEND_STEPS;
                result |= channel << shift;
            }
            return result;
        }
    }

}
