package dev.saturnclient.renderer;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;

/**
 * Remembers the last picture of a full-screen procedural backdrop and shows it again instead of working out every
 * pixel anew. A still backdrop (reduced animations) is drawn once; a moving one is redrawn only as often as its
 * interval asks, however high the frame rate is.
 */
public final class BackdropCache {
    /** Themed click GUI scenes: close to every frame at 60 to 80 fps, every second or third frame above that. */
    public static final BackdropCache MENU = new BackdropCache("menu", 0.012f);
    /** The slow clouds behind the title screen and the server list. */
    public static final BackdropCache SKY = new BackdropCache("sky", 0.030f);
    private static final float OPAQUE = 0.998f;
    private static final long UNUSED_NANOS = 5_000_000_000L;

    private final String name;
    private final float interval;
    private TextureTarget picture;
    private long key;
    private boolean ready;
    private long drawnAt;
    private long usedAt;
    private float frameTime = 1;

    private BackdropCache(String name, float interval) {
        this.name = name;
        this.interval = interval;
    }

    /**
     * Shows the remembered picture, or runs {@code scene} and remembers the result. The scene has to cover the whole
     * screen, and nothing else may have been drawn that it lets through. {@code key} stands for everything that
     * changes the picture except time.
     */
    public synchronized void draw(Renderer2D renderer, float width, float height, long key, boolean still, Runnable scene) {
        long now = System.nanoTime();
        frameTime = FrameClock.approach(frameTime, Math.min(1, (now - usedAt) * 1e-9f), 12, Math.min(0.1f, (now - usedAt) * 1e-9f));
        usedAt = now;
        if (renderer.opacity() < OPAQUE) {
            scene.run();
            return;
        }
        RenderTarget screen = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        boolean fresh = still || (now - drawnAt) * 1e-9f < interval;
        if (ready && fresh && this.key == key && picture.width == screen.width && picture.height == screen.height) {
            show(renderer, width, height);
            return;
        }
        scene.run();
        ready = false;
        // Below that frame rate every frame needs a new picture anyway, so copying it would only cost time.
        if (!still && frameTime >= interval) return;
        this.key = key;
        drawnAt = now;
        renderer.graphics.nextStratum();
        GuiGraphicsAccess.of(renderer.graphics).saturn$renderState().addGuiElement(new Marker(this,
                new ScreenRectangle(0, 0, renderer.graphics.guiWidth(), renderer.graphics.guiHeight())));
        renderer.graphics.nextStratum();
    }

    private void show(Renderer2D renderer, float width, float height) {
        // The GUI can be a fraction of a unit larger than the window; this keeps the copy pixel for pixel.
        float scale = (float) Minecraft.getInstance().getWindow().getGuiScale();
        float u = width * scale / picture.width, v = 1 - height * scale / picture.height;
        renderer.submitDeferred(RenderPipelines.GUI_TEXTURED, this::texture, 0, 0, width, height, (vertices, pose) -> {
            vertices.addVertexWith2DPose(pose, 0, 0).setUv(0, 1).setColor(-1);
            vertices.addVertexWith2DPose(pose, 0, height).setUv(0, v).setColor(-1);
            vertices.addVertexWith2DPose(pose, width, height).setUv(u, v).setColor(-1);
            vertices.addVertexWith2DPose(pose, width, 0).setUv(u, 1).setColor(-1);
        });
    }

    private TextureSetup texture() {
        return TextureSetup.singleTexture(picture.getColorTextureView(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
    }

    /** Called while the frame is being drawn, right after the scene and before anything on top of it. */
    static void capture(GuiElementRenderState marker, RenderTarget source) {
        ((Marker) marker).cache.remember(source);
    }

    static boolean isMarker(GuiElementRenderState element) {
        return element instanceof Marker;
    }

    private synchronized void remember(RenderTarget source) {
        if (picture == null || picture.width != source.width || picture.height != source.height) {
            release();
            picture = new TextureTarget("Saturn Client backdrop " + name, source.width, source.height, GpuFormat.RGBA8_UNORM, null);
        }
        BlurRenderer.copyScene(source, picture);
        ready = true;
    }

    /** Gives the memory back a few seconds after the menu was closed. */
    static void releaseUnused() {
        long now = System.nanoTime();
        for (BackdropCache cache : new BackdropCache[] {MENU, SKY}) {
            synchronized (cache) {
                if (cache.picture != null && now - cache.usedAt > UNUSED_NANOS) cache.release();
            }
        }
    }

    static void shutdown() {
        for (BackdropCache cache : new BackdropCache[] {MENU, SKY}) {
            synchronized (cache) {
                cache.release();
            }
        }
    }

    private void release() {
        ready = false;
        if (picture != null) picture.destroyBuffers();
        picture = null;
    }

    private record Marker(BackdropCache cache, ScreenRectangle bounds) implements GuiElementRenderState {
        @Override
        public RenderPipeline pipeline() {
            // Its own pipeline: next to a blur marker the two would otherwise merge into one draw.
            return Pipelines.GUI_BACKDROP_MARKER;
        }

        @Override
        public TextureSetup textureSetup() {
            return TextureSetup.noTexture();
        }

        @Override
        public ScreenRectangle scissorArea() {
            return null;
        }

        @Override
        public void buildVertices(VertexConsumer vertices) {
            vertices.addVertex(0, 0, 0).setColor(0);
            vertices.addVertex(0, bounds.height(), 0).setColor(0);
            vertices.addVertex(bounds.width(), bounds.height(), 0).setColor(0);
            vertices.addVertex(bounds.width(), 0, 0).setColor(0);
        }
    }
}
