package dev.saturnclient.systems.themes;

import dev.saturnclient.SaturnClient;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;

/**
 * Background pictures of the own themes. Every picture is drawn anew into a plain JPEG of at most full HD size before
 * it is kept or shared, so nothing else that was in the file, such as the place a photo was taken, comes along.
 */
public final class ThemePictures {
    /** What a theme shows; null fields mean that it isn't there yet. */
    public record Picture(Identifier texture, int width, int height) {
    }

    /** Told on the client thread; the message is empty when it worked. */
    public interface Done extends BiConsumer<String, Boolean> {
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(ThemePictures.class);
    private static final int WIDTH = 1920, HEIGHT = 1200, SMALL = 384;
    private static final int MAX_SIDE = 12000, MAX_FILE = 40 * 1024 * 1024;
    /** The same limits as on the server. */
    static final int MAX_BYTES = 640 * 1024, MAX_SMALL = 40 * 1024;
    private static final long UNUSED = 20_000_000_000L;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Saturn Client theme pictures");
        thread.setDaemon(true);
        return thread;
    });

    private static final class Slot {
        Picture picture;
        long usedAt;
        boolean busy;
        boolean failed;
    }

    private static final Map<String, Slot> SLOTS = new HashMap<>();
    private static int names;

    private ThemePictures() {
    }

    static Path file(UserTheme theme) {
        return UserThemes.folder().resolve(theme.id + ".jpg");
    }

    static Path smallFile(UserTheme theme) {
        return UserThemes.folder().resolve(theme.id + "-small.jpg");
    }

    // ------------------------------------------------------------------ showing

    /** The background of a theme, or null while it is loading or missing. */
    public static Picture full(UserTheme theme) {
        return get(theme.id + "/" + theme.picture, () -> Files.readAllBytes(file(theme)));
    }

    public static Picture small(UserTheme theme) {
        return get(theme.id + "/small/" + theme.picture, () -> Files.readAllBytes(smallFile(theme)));
    }

    interface Source {
        byte[] read() throws Exception;
    }

    static synchronized Picture get(String key, Source source) {
        long now = System.nanoTime();
        Slot slot = SLOTS.computeIfAbsent(key, ignored -> new Slot());
        slot.usedAt = now;
        if (slot.picture != null || slot.busy || slot.failed) return slot.picture;
        slot.busy = true;
        WORKER.execute(() -> {
            NativeImage image = null;
            try {
                image = pixels(decode(source.read()));
            } catch (Exception | OutOfMemoryError error) {
                LOGGER.warn("Could not load a theme picture: {}", error.toString());
            }
            NativeImage ready = image;
            Minecraft.getInstance().execute(() -> show(slot, ready));
        });
        return null;
    }

    private static synchronized void show(Slot slot, NativeImage image) {
        slot.busy = false;
        if (image == null) {
            slot.failed = true;
            return;
        }
        Identifier id = SaturnClient.id("themes/" + names++);
        int width = image.getWidth(), height = image.getHeight();
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(id::toString, image));
        slot.picture = new Picture(id, width, height);
        slot.usedAt = System.nanoTime();
        // Pictures nobody looks at any more give their memory back.
        for (Iterator<Slot> all = SLOTS.values().iterator(); all.hasNext();) {
            Slot old = all.next();
            if (old.busy || slot.usedAt - old.usedAt < UNUSED) continue;
            if (old.picture != null) Minecraft.getInstance().getTextureManager().release(old.picture.texture());
            all.remove();
        }
    }

    private static NativeImage pixels(BufferedImage image) {
        int width = image.getWidth(), height = image.getHeight();
        int[] row = new int[width];
        var copy = new NativeImage(width, height, false);
        for (int y = 0; y < height; y++) {
            image.getRGB(0, y, width, 1, row, 0, width);
            for (int x = 0; x < width; x++) copy.setPixel(x, y, row[x] | 0xFF000000);
        }
        return copy;
    }

    // ------------------------------------------------------------------ choosing and keeping

    /** Reads a picture file of any size and makes it the background of the theme. */
    public static void choose(UserTheme theme, Path source, Done done) {
        WORKER.execute(() -> {
            String problem = "";
            byte[] full = null, small = null;
            try {
                if (Files.size(source) > MAX_FILE) throw new IOException("That file is too large");
                BufferedImage image = decode(Files.readAllBytes(source));
                full = encode(fit(image, WIDTH, HEIGHT), MAX_BYTES);
                small = encode(fit(image, SMALL, SMALL), MAX_SMALL);
                keep(theme, full, small);
            } catch (IOException | RuntimeException | OutOfMemoryError error) {
                LOGGER.warn("Could not use the picture {}", source, error);
                problem = "Saturn can't read that picture. Use a PNG or JPG.";
            }
            String message = problem;
            Minecraft.getInstance().execute(() -> {
                if (message.isEmpty()) theme.picture++;
                done.accept(message, !message.isEmpty());
            });
        });
    }

    static void keep(UserTheme theme, byte[] full, byte[] small) throws IOException {
        Files.createDirectories(UserThemes.folder());
        Files.write(file(theme), full);
        Files.write(smallFile(theme), small);
    }

    static boolean copy(UserTheme from, UserTheme to) {
        try {
            Files.copy(file(from), file(to), StandardCopyOption.REPLACE_EXISTING);
            Files.copy(smallFile(from), smallFile(to), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException error) {
            LOGGER.warn("Could not copy a theme picture", error);
            return false;
        }
    }

    static void delete(UserTheme theme) {
        try {
            Files.deleteIfExists(file(theme));
            Files.deleteIfExists(smallFile(theme));
        } catch (IOException error) {
            LOGGER.warn("Could not delete a theme picture", error);
        }
    }

    /** Checks the size written in the file before any pixel is unpacked. */
    static BufferedImage decode(byte[] data) throws IOException {
        try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("Not a picture");
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 16 || height < 16 || width > MAX_SIDE || height > MAX_SIDE || (long) width * height > 64_000_000L) {
                    throw new IOException("Unusual picture size");
                }
                var param = reader.getDefaultReadParam();
                int skip = Math.max(1, Math.min(width / (WIDTH * 2), height / (HEIGHT * 2)));
                param.setSourceSubsampling(skip, skip, 0, 0);
                return reader.read(0, param);
            } finally {
                reader.dispose();
            }
        }
    }

    private static BufferedImage fit(BufferedImage image, int maxWidth, int maxHeight) {
        float scale = Math.min(1, Math.min(maxWidth / (float) image.getWidth(), maxHeight / (float) image.getHeight()));
        int width = Math.max(1, Math.round(image.getWidth() * scale)), height = Math.max(1, Math.round(image.getHeight() * scale));
        // Halving step by step keeps thin lines that one big step would lose.
        BufferedImage now = image;
        int w = now.getWidth(), h = now.getHeight();
        do {
            w = Math.max(width, w / 2);
            h = Math.max(height, h / 2);
            var next = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = next.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(now, 0, 0, w, h, Color.BLACK, null);
            g.dispose();
            now = next;
        } while (w != width || h != height);
        return now;
    }

    private static byte[] encode(BufferedImage image, int limit) throws IOException {
        byte[] data = null;
        for (float quality = .88f; quality > .2f; quality -= .1f) {
            var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
            var bytes = new ByteArrayOutputStream();
            try (var output = ImageIO.createImageOutputStream(bytes)) {
                ImageWriteParam param = writer.getDefaultWriteParam();
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(quality);
                writer.setOutput(output);
                writer.write(null, new IIOImage(image, null, null), param);
            } finally {
                writer.dispose();
            }
            data = bytes.toByteArray();
            if (data.length <= limit) return data;
        }
        return encode(fit(image, image.getWidth() * 3 / 4, image.getHeight() * 3 / 4), limit);
    }

    // ------------------------------------------------------------------ colors out of a picture

    /** Finds main, second and third color, base and text in the picture of a theme. */
    public static void colors(UserTheme theme, BiConsumer<int[], Boolean> done) {
        WORKER.execute(() -> {
            int[] found = null;
            try {
                found = palette(decode(Files.readAllBytes(smallFile(theme))));
            } catch (IOException | RuntimeException error) {
                LOGGER.warn("Could not read the colors of a theme picture", error);
            }
            int[] colors = found;
            Minecraft.getInstance().execute(() -> done.accept(colors, colors == null));
        });
    }

    /** Strong colors count more than large gray areas, and the three picked ones differ clearly in hue. */
    static int[] palette(BufferedImage image) {
        int bins = 24;
        double[] weight = new double[bins];
        double[][] sum = new double[bins][3];
        float[] hsb = new float[3];
        double baseR = 0, baseG = 0, baseB = 0;
        int count = 0;
        for (int y = 0; y < image.getHeight(); y += 2) {
            for (int x = 0; x < image.getWidth(); x += 2) {
                int rgb = image.getRGB(x, y);
                int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
                Color.RGBtoHSB(r, g, b, hsb);
                baseR += r;
                baseG += g;
                baseB += b;
                count++;
                double w = Math.pow(hsb[1], 1.6) * Math.pow(hsb[2], 1.2);
                int bin = Math.min(bins - 1, (int) (hsb[0] * bins));
                weight[bin] += w;
                sum[bin][0] += r * w;
                sum[bin][1] += g * w;
                sum[bin][2] += b * w;
            }
        }
        int[] result = new int[5];
        double[] left = weight.clone();
        float lastHue = .72f;
        for (int pick = 0; pick < 3; pick++) {
            int best = 0;
            for (int i = 1; i < bins; i++) if (left[i] > left[best]) best = i;
            float hue, saturation;
            if (left[best] < count * .002) {
                // Not enough color in it: a neighbor of the one before.
                hue = lastHue + (pick == 0 ? 0 : .09f);
                saturation = pick == 0 && left[best] < count * .0004 ? .12f : .5f;
            } else {
                Color.RGBtoHSB((int) (sum[best][0] / weight[best]), (int) (sum[best][1] / weight[best]), (int) (sum[best][2] / weight[best]), hsb);
                hue = hsb[0];
                saturation = Math.clamp(hsb[1] * 1.15f, .35f, .85f);
            }
            lastHue = hue;
            result[pick] = 0xFF000000 | Color.HSBtoRGB(hue, saturation, 1);
            for (int d = -2; d <= 2; d++) left[Math.floorMod(best + d, bins)] = 0;
        }
        Color.RGBtoHSB((int) (baseR / count), (int) (baseG / count), (int) (baseB / count), hsb);
        result[3] = 0xFF000000 | Color.HSBtoRGB(hsb[0], Math.min(.6f, hsb[1] + .1f), .07f);
        result[4] = 0xFF000000 | Color.HSBtoRGB(hsb[0], .04f, .98f);
        return result;
    }
}
