package dev.saturnclient.renderer;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A streamed frame sequence used as a pure-Java stand-in for MP4 playback. */
public final class FramePack implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(FramePack.class);
    private static final List<String> EXTENSIONS = List.of(".png", ".jpg", ".jpeg");
    private static final int PREFETCH = 12;
    private static final int MAX_TEXTURE_WIDTH = 960;
    private static final int MAX_TEXTURE_HEIGHT = 540;

    private static final ThreadLocal<ImageReader> JPEG_READER = ThreadLocal.withInitial(() -> {
        var readers = ImageIO.getImageReadersByFormatName("jpeg");
        if (!readers.hasNext()) throw new IllegalStateException("No JPEG image reader available");
        return readers.next();
    });
    private static final ThreadLocal<byte[]> RGBA_BUFFER = ThreadLocal.withInitial(() -> new byte[0]);
    private static final ThreadLocal<BufferedImage> SCALED_BUFFER =
            ThreadLocal.withInitial(() -> new BufferedImage(1, 1, BufferedImage.TYPE_3BYTE_BGR));

    private final Path base;
    private final List<Path> frames;
    private final Map<Integer, NativeImage> decoded = new HashMap<>();
    private final Deque<NativeImage> spare = new ArrayDeque<>();
    private final Set<Integer> queued = new HashSet<>();

    private DynamicTexture texture;
    private ExecutorService decoders;
    private boolean ready;
    private boolean closed;
    private int attempts;
    private long nextAttemptMillis;
    private long nextDecode;
    private long generation;
    private int decodeFailures;
    private int imageWidth;
    private int imageHeight;
    private float elapsed;
    private int index = -1;

    private FramePack(Path base, List<Path> frames) {
        this.base = base;
        this.frames = frames;
    }

    /**
     * Resolves the active pack, falling back to the normal Minecraft profile when
     * a development launcher uses a separate game directory. Without this, a
     * perfectly good installed frame pack is treated as missing and the menu
     * drops to the procedural placeholder instead of the preview footage.
     */
    public static Path resolvePack(String folder) {
        for (Path root : roots()) {
            Path candidate = root.resolve("Saturn Client").resolve("cinematic").resolve(folder);
            if (Files.isDirectory(candidate.resolve("frames"))) return candidate;
        }
        return roots().getFirst().resolve("Saturn Client").resolve("cinematic").resolve(folder);
    }

    private static List<Path> roots() {
        LinkedHashSet<Path> roots = new LinkedHashSet<>();
        roots.add(Minecraft.getInstance().gameDirectory.toPath().toAbsolutePath().normalize());
        String appData = System.getenv("APPDATA");
        if (appData != null && !appData.isBlank()) {
            roots.add(Paths.get(appData).resolve(".minecraft").toAbsolutePath().normalize());
        }
        String home = System.getProperty("user.home");
        if (home != null && !home.isBlank()) {
            roots.add(Paths.get(home).resolve(".minecraft").toAbsolutePath().normalize());
        }
        roots.add(Paths.get("run").toAbsolutePath().normalize());
        return List.copyOf(roots);
    }

    public static FramePack load(String folder, String directory) {
        Path base = resolvePack(folder).resolve(directory);
        List<Path> found = list(base);
        if (found.isEmpty()) {
            LOGGER.warn("No cinematic images found in {}", base);
        }
        FramePack pack = new FramePack(base, found);
        pack.ensureReady();
        return pack;
    }

    private static List<Path> list(Path directory) {
        if (!Files.isDirectory(directory)) return List.of();
        try (var stream = Files.list(directory)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> {
                        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                        return EXTENSIONS.stream().anyMatch(name::endsWith);
                    })
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();
        } catch (IOException error) {
            return List.of();
        }
    }

    private static boolean isJpeg(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".jpg") || name.endsWith(".jpeg");
    }

    /**
     * Decodes frame images with the JDK image reader and resizes them before
     * they reach the GPU. A 1920x1080 JPEG becomes a 960x540 texture, which
     * keeps the full-screen scene sharp while cutting the per-frame upload by
     * four. Worker threads do the heavy decode; the render thread only copies
     * the finished pixels into the dynamic texture.
     */
    private static NativeImage scaledImage(BufferedImage source, int targetWidth, int targetHeight)
            throws IOException {
        BufferedImage scaled = scale(source, targetWidth, targetHeight);
        NativeImage image = new NativeImage(targetWidth, targetHeight, false);
        try {
            fill(scaled, image);
            return image;
        } catch (IOException | RuntimeException error) {
            image.close();
            throw error;
        }
    }

    private static int[] targetSize(int width, int height) {
        float scale = Math.min(1f, Math.min(MAX_TEXTURE_WIDTH / (float) width,
                MAX_TEXTURE_HEIGHT / (float) height));
        return new int[]{Math.max(1, Math.round(width * scale)),
                Math.max(1, Math.round(height * scale))};
    }

    private static BufferedImage scale(BufferedImage source, int width, int height) {
        int type = source.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB
                : BufferedImage.TYPE_3BYTE_BGR;
        BufferedImage target = SCALED_BUFFER.get();
        if (target.getWidth() != width || target.getHeight() != height || target.getType() != type) {
            target = new BufferedImage(width, height, type);
            SCALED_BUFFER.set(target);
        }
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.Src);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING,
                    RenderingHints.VALUE_RENDER_SPEED);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    private static BufferedImage readFrame(Path path) throws IOException {
        if (isJpeg(path)) return readJpeg(path);
        try (InputStream input = Files.newInputStream(path)) {
            BufferedImage image = ImageIO.read(input);
            if (image == null) throw new IOException("Unsupported frame image: " + path);
            return image;
        }
    }

    private static BufferedImage readJpeg(Path path) throws IOException {
        ImageReader reader = JPEG_READER.get();
        try (InputStream input = Files.newInputStream(path);
             ImageInputStream stream = ImageIO.createImageInputStream(input)) {
            reader.setInput(stream);
            try {
                BufferedImage image = reader.read(0);
                if (image == null) throw new IOException("Unsupported frame image: " + path);
                return image;
            } finally {
                reader.reset();
            }
        }
    }

    private static void fill(BufferedImage source, NativeImage target) throws IOException {
        int width = source.getWidth();
        int height = source.getHeight();
        if (target.getWidth() != width || target.getHeight() != height) {
            throw new IOException("Frame size mismatch: " + width + "x" + height);
        }
        int pixels = width * height;
        int needed = pixels * 4;
        byte[] rgba = RGBA_BUFFER.get();
        if (rgba.length < needed) rgba = new byte[needed];

        int type = source.getType();
        if (type == BufferedImage.TYPE_3BYTE_BGR || type == BufferedImage.TYPE_4BYTE_ABGR) {
            byte[] bytes = ((DataBufferByte) source.getRaster().getDataBuffer()).getData();
            int step = type == BufferedImage.TYPE_3BYTE_BGR ? 3 : 4;
            int offset = type == BufferedImage.TYPE_3BYTE_BGR ? 0 : 1;
            int in = offset;
            int out = 0;
            for (int pixel = 0; pixel < pixels; pixel++) {
                rgba[out++] = bytes[in + 2];
                rgba[out++] = bytes[in + 1];
                rgba[out++] = bytes[in];
                rgba[out++] = type == BufferedImage.TYPE_3BYTE_BGR ? (byte) 0xFF : bytes[in - 1];
                in += step;
            }
        } else if (type == BufferedImage.TYPE_INT_RGB || type == BufferedImage.TYPE_INT_ARGB) {
            int[] ints = ((DataBufferInt) source.getRaster().getDataBuffer()).getData();
            int out = 0;
            for (int pixel = 0; pixel < pixels; pixel++) {
                int value = ints[pixel];
                rgba[out++] = (byte) ((value >> 16) & 0xFF);
                rgba[out++] = (byte) ((value >> 8) & 0xFF);
                rgba[out++] = (byte) (value & 0xFF);
                rgba[out++] = (byte) (type == BufferedImage.TYPE_INT_ARGB ? (value >>> 24) : 0xFF);
            }
        } else {
            int[] argb = source.getRGB(0, 0, width, height, null, 0, width);
            int out = 0;
            for (int pixel = 0; pixel < pixels; pixel++) {
                int value = argb[pixel];
                rgba[out++] = (byte) ((value >> 16) & 0xFF);
                rgba[out++] = (byte) ((value >> 8) & 0xFF);
                rgba[out++] = (byte) (value & 0xFF);
                rgba[out++] = (byte) (value >>> 24);
            }
        }

        ByteBuffer bytes = target.getPixelBytes();
        bytes.clear();
        bytes.put(rgba, 0, needed);
    }

    private NativeImage decodeInto(NativeImage target, Path path) throws IOException {
        fill(scale(readFrame(path), target.getWidth(), target.getHeight()), target);
        return target;
    }

    private NativeImage acquireImage() {
        NativeImage image;
        synchronized (this) {
            image = spare.pollLast();
        }
        if (image != null && image.getWidth() == imageWidth && image.getHeight() == imageHeight) {
            return image;
        }
        if (image != null) image.close();
        return new NativeImage(imageWidth, imageHeight, false);
    }

    private void recycle(NativeImage image) {
        if (image == null) return;
        synchronized (this) {
            if (closed || image.getWidth() != imageWidth || image.getHeight() != imageHeight) {
                image.close();
                return;
            }
            spare.addLast(image);
        }
    }

    private void clearDecoded() {
        for (NativeImage image : decoded.values()) recycle(image);
        decoded.clear();
        queued.clear();
    }

    private void startDecoders() {
        if (decoders != null || closed) return;
        int workers = Math.max(3, Math.min(6, Runtime.getRuntime().availableProcessors() / 2));
        decoders = Executors.newFixedThreadPool(workers, runnable -> {
            Thread thread = new Thread(runnable, "Saturn Client frame decoder");
            thread.setDaemon(true);
            return thread;
        });
    }

    private synchronized void request(int frameIndex) {
        if (closed || decoders == null || queued.contains(frameIndex)) return;
        queued.add(frameIndex);
        long decodeGeneration = generation;
        try {
            decoders.submit(() -> decodeTask(frameIndex, decodeGeneration));
        } catch (RuntimeException rejected) {
            queued.remove(frameIndex);
        }
    }

    private synchronized void scheduleAhead() {
        if (closed || decoders == null || frames.size() < 2) return;
        int guard = 0;
        while (decoded.size() + queued.size() < PREFETCH && guard++ < frames.size() + PREFETCH) {
            int frameIndex = (int) (nextDecode++ % frames.size());
            request(frameIndex);
        }
    }

    private void decodeTask(int frameIndex, long decodeGeneration) {
        NativeImage image = null;
        try {
            image = decodeInto(acquireImage(), frames.get(frameIndex));
        } catch (Exception error) {
            recycle(image);
            synchronized (this) {
                queued.remove(frameIndex);
                if (++decodeFailures % 60 == 1) {
                    LOGGER.warn("Could not decode cinematic frame {}", frames.get(frameIndex), error);
                }
                scheduleAhead();
            }
            return;
        }

        boolean accepted = false;
        synchronized (this) {
            queued.remove(frameIndex);
            if (!closed && decodeGeneration == generation && texture != null) {
                decoded.put(frameIndex, image);
                accepted = true;
                scheduleAhead();
            }
        }
        if (!accepted) recycle(image);
    }

    /**
     * Texture upload is deferred until the render thread has a live device. If
     * the first attempt happens too early the pack retries once a second, so a
     * perfectly good frame folder can never leave the menu with no animation.
     */
    private synchronized void ensureReady() {
        if (ready || frames.isEmpty() || closed) return;
        long now = System.currentTimeMillis();
        if (now < nextAttemptMillis) return;
        nextAttemptMillis = now + 1000L;
        attempts++;

        try {
            // DynamicTexture owns (and uploads) the image, so do not recycle it here.
            BufferedImage firstSource = readFrame(frames.getFirst());
            int[] size = targetSize(firstSource.getWidth(), firstSource.getHeight());
            NativeImage first = scaledImage(firstSource, size[0], size[1]);
            DynamicTexture next = new DynamicTexture(() -> "Saturn Client " + base, first) {
                {
                    sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
                }
            };
            texture = next;
            imageWidth = size[0];
            imageHeight = size[1];
            index = 0;
            generation++;
            nextDecode = 1;
            clearDecoded();
            startDecoders();
            scheduleAhead();
            ready = true;
            LOGGER.info("Loaded {} cinematic frames from {}", frames.size(), base);
        } catch (Exception error) {
            if (texture != null) {
                texture.close();
                texture = null;
            }
            if (attempts == 1 || attempts % 60 == 0) {
                LOGGER.warn("Could not load cinematic frames from {} ({} found)", base, frames.size(), error);
            }
        }
    }

    public synchronized boolean loaded() {
        ensureReady();
        return ready && texture != null && !frames.isEmpty();
    }

    public int frameCount() {
        return frames.size();
    }

    /** Current frame as a 0..1 loop position, used to sync audio with baked-in motion. */
    public float progress() {
        if (!loaded()) return 0;
        return Math.max(0, index) / (float) Math.max(1, frames.size() - 1);
    }

    public float durationSeconds(int fps) {
        return frames.size() / (float) Math.max(1, fps);
    }

    public void tick(float delta, int fps) {
        if (!loaded()) return;
        elapsed += delta * Math.max(1, fps);
        while (elapsed >= 1) {
            elapsed -= 1;
            synchronized (this) {
                apply((index + 1) % frames.size());
            }
        }
    }

    public void reset() {
        elapsed = 0;
        synchronized (this) {
            if (texture == null || frames.isEmpty()) return;
            generation++;
            clearDecoded();
            NativeImage first = null;
            try {
                first = decodeInto(acquireImage(), frames.getFirst());
                NativeImage pixels = texture.getPixels();
                if (pixels.getWidth() != first.getWidth() || pixels.getHeight() != first.getHeight()) {
                    throw new IOException("Frame size mismatch on reset");
                }
                pixels.copyFrom(first);
                texture.upload();
                index = 0;
                nextDecode = 1;
                scheduleAhead();
            } catch (Exception error) {
                LOGGER.warn("Could not reset cinematic frames from {}", base, error);
            } finally {
                recycle(first);
            }
        }
    }

    private boolean apply(int next) {
        if (texture == null) return false;
        if (next == index) return index >= 0;

        NativeImage frame;
        synchronized (this) {
            frame = decoded.remove(next);
            if (frame == null) {
                request(next);
                return false;
            }
        }
        try {
            NativeImage pixels = texture.getPixels();
            if (pixels.getWidth() != frame.getWidth() || pixels.getHeight() != frame.getHeight()) return false;
            pixels.copyFrom(frame);
            texture.upload();
            index = next;
            return true;
        } finally {
            recycle(frame);
            synchronized (this) {
                scheduleAhead();
            }
        }
    }

    /** Uses Minecraft's own blit render state for the full-screen frame layer. */
    public void render(GuiGraphicsExtractor graphics, float x, float y, float width, float height) {
        if (!loaded()) return;
        float[] uv = cover(Math.round(width), Math.round(height));
        graphics.blit(texture.getTextureView(), texture.getSampler(),
                Math.round(x), Math.round(y), Math.round(width), Math.round(height),
                uv[0], uv[1], uv[2], uv[3]);
    }

    /** Kept for overlays that need an alpha tint, such as the secondary bus layer. */
    public void render(Renderer2D renderer, float x, float y, float width, float height, int tint) {
        if (!loaded()) return;
        float[] uv = cover(Math.round(width), Math.round(height));
        renderer.textures.image(texture.getTextureView(), texture.getSampler(),
                x, y, width, height, uv[0], uv[1], uv[2], uv[3], tint);
    }

    private float[] cover(float targetWidth, float targetHeight) {
        float source = (float) texture.getPixels().getWidth() / texture.getPixels().getHeight();
        float target = targetWidth / Math.max(1, targetHeight);
        if (target > source) {
            float visible = source / target;
            float half = (1 - visible) / 2;
            return new float[]{0, half, 1, 1 - half};
        }
        float visible = target / source;
        float half = (1 - visible) / 2;
        return new float[]{half, 0, 1 - half, 1};
    }

    @Override
    public synchronized void close() {
        closed = true;
        generation++;
        if (decoders != null) {
            decoders.shutdownNow();
            decoders = null;
        }
        clearDecoded();
        for (NativeImage image : spare) image.close();
        spare.clear();
        if (texture != null) texture.close();
        texture = null;
        ready = false;
        index = -1;
    }
}
