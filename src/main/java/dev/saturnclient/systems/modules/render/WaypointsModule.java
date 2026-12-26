package dev.saturnclient.systems.modules.render;

import dev.saturnclient.renderer.SaturnStyle;
import org.joml.Vector4f;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.utils.hud.HudPlacement;
import dev.saturnclient.systems.modules.client.StreamProofModule;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.HandShaderRenderer;
import dev.saturnclient.renderer.ScreenSpaceLine;
import dev.saturnclient.renderer.ThemeColors;
import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.config.SafeFiles;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.render.GlowSettings;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * World-anchored waypoints: press the create bind on a block to start a waypoint,
 * keep holding to expand it across more blocks (multi-block
 * regions), release to commit. Remove bind deletes the waypoint under the
 * crosshair. Regions are per-dimension and persist to config/saturn-waypoints.json.
 */
public final class WaypointsModule extends Module {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Random RANDOM = new Random();
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("SaturnClient");
    /** Screen-space thick quads for the region edges (LINES needs normals + width and drew nothing). */
    private static final RenderType EDGE = RenderType.create("saturn_waypoint_edge",
            RenderSetup.builder(RenderPipeline.builder(RenderPipelines.LIGHTNING_SNIPPET)
                    .withLocation(SaturnClient.id("pipeline/waypoint_edge"))
                    .withCull(false)
                    .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).build()).createRenderSetup());
    private static final float LABEL_SIZE = 12;
    private static WaypointsModule instance;

    private final BindSetting createBind = addSetting(new BindSetting("Create bind"));
    private final BooleanSetting labels = addSetting(new BooleanSetting("Labels", true));
    private final BooleanSetting fill = addSetting(new BooleanSetting("Fill", true));
    private final BooleanSetting glow = addSetting(new BooleanSetting("Glow", true));
    private final BooleanSetting pulse = addSetting(new BooleanSetting("Pulse", true));
    private final dev.saturnclient.settings.ActionSetting clearAll = addSetting(new dev.saturnclient.settings.ActionSetting("Clear all", this::clearAll));
    private final GlowSettings shader = new GlowSettings(this::addSetting, () -> true, 0);
    private final HandShaderRenderer renderer = new HandShaderRenderer();
    private final List<Waypoint> waypoints = new ArrayList<>();
    private Waypoint expanding;
    private boolean createWasDown;
    private boolean loaded;

    private static class Waypoint {
        String name;
        String dimension;
        /** Server address or singleplayer world; null in files from older versions, which show everywhere. */
        String world;
        int minX, minY, minZ, maxX, maxY, maxZ;

        boolean contains(int x, int y, int z) {
            return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
        }

        void expand(BlockPos pos) {
            minX = Math.min(minX, pos.getX());
            minY = Math.min(minY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX());
            maxY = Math.max(maxY, pos.getY());
            maxZ = Math.max(maxZ, pos.getZ());
        }
    }

    private static class Store {
        List<Waypoint> waypoints = new ArrayList<>();
    }

    public WaypointsModule() {
        super("Waypoints", "Marks spots with a box, name and distance. Hold the create key to mark several blocks, or sneak with it to delete.", Category.RENDER);
        instance = this;
        setEnabled(true);
    }

    @Override
    public void onConfigLoaded() {
        // Never let the module toggle share the create bind: pressing it would
        // then switch the module (and therefore the waypoint handler) off.
        if (createBind.get() != -1 && createBind.get().equals(bind().get())) {
            bind().bind(-1);
        }
    }

    @Override
    public boolean toggleBindBlocked() {
        return createBind.get() != -1 && createBind.get().equals(bind().get());
    }

    /** Adds a single-block waypoint from chat-coordinate parsing. */
    public static void addChatWaypoint(int x, int y, int z) {
        if (instance == null) {
            return;
        }
        instance.load();
        String name = "Chat " + x + " " + z;
        String dimension = instance.dimension();
        // Repeated chat lines (death spam, mob info) must not rewrite the file
        // or shuffle the list - only replace the waypoint when it moved.
        for (Waypoint existing : instance.waypoints) {
            if (existing.name.equals(name) && instance.here(existing)
                    && existing.minX == x && existing.maxX == x
                    && existing.minY == y && existing.maxY == y
                    && existing.minZ == z && existing.maxZ == z) {
                return;
            }
        }
        Waypoint waypoint = new Waypoint();
        waypoint.name = name;
        waypoint.dimension = dimension;
        waypoint.world = world();
        waypoint.minX = waypoint.maxX = x;
        waypoint.minY = waypoint.maxY = y;
        waypoint.minZ = waypoint.maxZ = z;
        instance.waypoints.removeIf(existing -> existing.name.equals(waypoint.name) && instance.here(existing));
        instance.waypoints.add(waypoint);
        instance.save();
    }

    public boolean active() {
        var client = Minecraft.getInstance();
        return isEnabled() && client.player != null && client.level != null && !client.gui.hud.isHidden();
    }

    @Override
    public void tick(Minecraft client) {
        if (client.player == null || client.level == null) {
            expanding = null;
            createWasDown = false;
            return;
        }
        load();
        boolean createDown = createBind.isDown();
        if (!createDown) {
            if (createWasDown) {
                // Release commits the region.
                expanding = null;
                save();
            }
            createWasDown = false;
            return;
        }
        if (!(client.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            createWasDown = true;
            return;
        }
        BlockPos pos = hit.getBlockPos();
        boolean sneak = com.mojang.blaze3d.platform.InputConstants.isKeyDown(com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT)
                || com.mojang.blaze3d.platform.InputConstants.isKeyDown(com.mojang.blaze3d.platform.InputConstants.KEY_RSHIFT);
        if (!createWasDown) {
            Waypoint existing = regionAt(pos);
            if (sneak) {
                // Sneak + create bind = delete the region under the crosshair.
                if (existing != null) {
                    waypoints.remove(existing);
                    save();
                    notify(client, "Waypoint removed");
                }
                expanding = null;
            } else if (existing != null) {
                // Press on an existing region and drag to extend it.
                expanding = existing;
            } else {
                expanding = new Waypoint();
                expanding.name = nextName();
                expanding.dimension = dimension();
                expanding.world = world();
                expanding.minX = expanding.maxX = pos.getX();
                expanding.minY = expanding.maxY = pos.getY();
                expanding.minZ = expanding.maxZ = pos.getZ();
                waypoints.add(expanding);
                save();
                notify(client, expanding.name + " created");
            }
        } else if (expanding != null && !expanding.contains(pos.getX(), pos.getY(), pos.getZ())) {
            // Held: keep absorbing blocks the crosshair passes over.
            expanding.expand(pos);
        }
        createWasDown = true;
    }

    private void clearAll() {
        waypoints.clear();
        expanding = null;
        save();
        notify(Minecraft.getInstance(), "Waypoints cleared");
    }

    private static void notify(Minecraft client, String message) {
        if (client.player != null) {
            client.player.sendSystemMessage(net.minecraft.network.chat.Component.literal(message));
        }
    }

    private Waypoint regionAt(BlockPos pos) {
        for (Waypoint waypoint : waypoints) {
            if (here(waypoint) && waypoint.contains(pos.getX(), pos.getY(), pos.getZ())) {
                return waypoint;
            }
        }
        return null;
    }

    /** First free number, so deleting one never leaves two with the same name. */
    private String nextName() {
        int number = 1;
        while (true) {
            String name = "Waypoint " + number++;
            if (waypoints.stream().noneMatch(waypoint -> here(waypoint) && name.equals(waypoint.name))) return name;
        }
    }

    private boolean here(Waypoint waypoint) {
        return dimension().equals(waypoint.dimension) && (waypoint.world == null || waypoint.world.equals(world()));
    }

    private static String world() {
        var client = Minecraft.getInstance();
        if (client.getCurrentServer() != null) return client.getCurrentServer().ip;
        var server = client.getSingleplayerServer();
        return server == null ? "" : "local:" + server.getWorldData().getLevelName();
    }

    @EventHandler(priority = 28)
    private void onOverlayRender(OverlayRenderEvent event) {
        if (!active() || !labels.get() || waypoints.isEmpty() || StreamProofModule.hideHud()) return;
        var client = event.client();
        var graphics = event.graphics();
        var camera = client.gameRenderer.mainCamera();
        var matrix = camera.getViewRotationProjectionMatrix(new Matrix4f());
        float scale = HudPlacement.scale(client);
        float viewportWidth = graphics.guiWidth() / scale;
        float viewportHeight = graphics.guiHeight() / scale;
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.scale(scale);
        try (var text = new Renderer2D(graphics)) {
            for (Waypoint waypoint : waypoints) {
                if (!here(waypoint)) continue;
                var anchor = new Vec3((waypoint.minX + waypoint.maxX + 1) / 2.0, waypoint.maxY + 1.6,
                        (waypoint.minZ + waypoint.maxZ + 1) / 2.0);
                var relative = anchor.subtract(camera.position());
                var projected = matrix.transform(new Vector4f((float) relative.x, (float) relative.y, (float) relative.z, 1));
                if (!projected.isFinite() || projected.w <= 0.001f) continue;
                float x = (projected.x / projected.w + 1) * viewportWidth / 2;
                float y = (1 - projected.y / projected.w) * viewportHeight / 2;
                if (x < 0 || x > viewportWidth || y < 0 || y > viewportHeight) continue;
                String label = waypoint.name + "  " + Math.round(anchor.distanceTo(client.player.position())) + "m";
                text.text.draw(label, x - text.text.measure(label, LABEL_SIZE).width() / 2,
                        y - text.text.lineHeight(LABEL_SIZE), LABEL_SIZE, SaturnStyle.text(), true);
            }
        } finally {
            pose.popMatrix();
        }
    }

    private String dimension() {
        var client = Minecraft.getInstance();
        return client.level == null ? "" : client.level.dimension().identifier().toString();
    }

    public void render(CameraRenderState camera, FeatureRenderDispatcher dispatcher, RenderTarget output,
                       GraphicsResourceAllocator allocator) {
        if (!active() || camera.isPanoramicMode) {
            return;
        }
        load();
        if (waypoints.isEmpty()) {
            return;
        }
        var storage = new SubmitNodeStorage();
        var origin = camera.pos;
        var projection = new Matrix4f(camera.projectionMatrix).mul(camera.viewRotationMatrix);
        var inverse = new Matrix4f(projection).invert();
        var window = Minecraft.getInstance().getWindow();
        int pixelsWide = window.getWidth();
        int pixelsTall = window.getHeight();
        float wave = pulse.get() ? 0.55f + 0.25f * (float) Math.sin(System.currentTimeMillis() * 0.004) : 0.75f;
        int accent = ThemeColors.primary();
        int submitted = 0;
        for (Waypoint waypoint : waypoints) {
            if (!here(waypoint)) {
                continue;
            }
            boolean building = waypoint == expanding;
            float wave2 = pulse.get() ? 0.7f + 0.3f * wave : 1f;
            int fillColor = (int) ((building ? 0x66 : 0x44) * wave2) << 24 | (accent & 0x00FFFFFF);
            int edgeColor = (building ? 0xFF : 0xC0) << 24 | (accent & 0x00FFFFFF);
            float x0 = (float) (waypoint.minX - origin.x - 0.01);
            float y0 = (float) (waypoint.minY - origin.y - 0.01);
            float z0 = (float) (waypoint.minZ - origin.z - 0.01);
            float x1 = (float) (waypoint.maxX - origin.x + 1.01);
            float y1 = (float) (waypoint.maxY - origin.y + 1.01);
            float z1 = (float) (waypoint.maxZ - origin.z + 1.01);
            boolean solid = fill.get();
            if (solid) {
                storage.submitCustomGeometry(new PoseStack(), RenderTypes.lightning(), (transform, vertices) -> {
                    var pose = transform.pose();
                    quad(vertices, pose, fillColor, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1);
                    quad(vertices, pose, fillColor, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);
                    quad(vertices, pose, fillColor, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0);
                    quad(vertices, pose, fillColor, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1);
                    quad(vertices, pose, fillColor, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0);
                    quad(vertices, pose, fillColor, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1);
                });
            }
            // The vanilla LINES pipeline expects POSITION_COLOR_NORMAL_LINE_WIDTH; we only
            // wrote position+color, so the lines collapsed to zero width. Build screen-space
            // quads instead, the same way the trajectory renderer draws thick lines.
            storage.submitCustomGeometry(new PoseStack(), EDGE, (transform, vertices) ->
                    outline(vertices, transform.pose(), projection, inverse, pixelsWide, pixelsTall, edgeColor,
                            x0, y0, z0, x1, y1, z1));
            submitted++;
        }
        if (submitted == 0) {
            return;
        }
        if (glow.get() && renderer.glowAvailable()) {
            renderer.renderWorld(camera, dispatcher, storage, output, allocator, this::configure);
        } else {
            renderer.renderDirect(camera, dispatcher, storage, output, allocator);
        }
    }

    private static void outline(VertexConsumer vertices, Matrix4f pose, Matrix4fc projection, Matrix4fc inverse,
                                int pixelsWide, int pixelsTall, int color,
                                float x0, float y0, float z0, float x1, float y1, float z1) {
        edge(vertices, pose, projection, inverse, pixelsWide, pixelsTall, color, x0, y0, z0, x1, y0, z0);
        edge(vertices, pose, projection, inverse, pixelsWide, pixelsTall, color, x1, y0, z0, x1, y0, z1);
        edge(vertices, pose, projection, inverse, pixelsWide, pixelsTall, color, x1, y0, z1, x0, y0, z1);
        edge(vertices, pose, projection, inverse, pixelsWide, pixelsTall, color, x0, y0, z1, x0, y0, z0);
        edge(vertices, pose, projection, inverse, pixelsWide, pixelsTall, color, x0, y1, z0, x1, y1, z0);
        edge(vertices, pose, projection, inverse, pixelsWide, pixelsTall, color, x1, y1, z0, x1, y1, z1);
        edge(vertices, pose, projection, inverse, pixelsWide, pixelsTall, color, x1, y1, z1, x0, y1, z1);
        edge(vertices, pose, projection, inverse, pixelsWide, pixelsTall, color, x0, y1, z1, x0, y1, z0);
        edge(vertices, pose, projection, inverse, pixelsWide, pixelsTall, color, x0, y0, z0, x0, y1, z0);
        edge(vertices, pose, projection, inverse, pixelsWide, pixelsTall, color, x1, y0, z0, x1, y1, z0);
        edge(vertices, pose, projection, inverse, pixelsWide, pixelsTall, color, x1, y0, z1, x1, y1, z1);
        edge(vertices, pose, projection, inverse, pixelsWide, pixelsTall, color, x0, y0, z1, x0, y1, z1);
    }

    private static void edge(VertexConsumer vertices, Matrix4f pose, Matrix4fc projection, Matrix4fc inverse,
                             int pixelsWide, int pixelsTall, int color,
                             float ax, float ay, float az, float bx, float by, float bz) {
        Vec3[] corners = ScreenSpaceLine.quad(projection, inverse,
                new Vec3(ax, ay, az), new Vec3(bx, by, bz), pixelsWide, pixelsTall, 2f);
        if (corners == null) {
            return;
        }
        for (Vec3 corner : corners) {
            vertices.addVertex(pose, (float) corner.x, (float) corner.y, (float) corner.z).setColor(color);
        }
    }

    private static void quad(VertexConsumer vertices, Matrix4f pose, int color, float ax, float ay, float az,
                             float bx, float by, float bz, float cx, float cy, float cz, float dx, float dy, float dz) {
        vertices.addVertex(pose, ax, ay, az).setColor(color);
        vertices.addVertex(pose, bx, by, bz).setColor(color);
        vertices.addVertex(pose, cx, cy, cz).setColor(color);
        vertices.addVertex(pose, dx, dy, dz).setColor(color);
        vertices.addVertex(pose, dx, dy, dz).setColor(color);
        vertices.addVertex(pose, cx, cy, cz).setColor(color);
        vertices.addVertex(pose, bx, by, bz).setColor(color);
        vertices.addVertex(pose, ax, ay, az).setColor(color);
    }

    private void configure(PostChain chain) {
        shader.configure(chain, ThemeColors.primary());
    }

    // ---------------------------------------------------------------- persistence

    private void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        try {
            Path path = path();
            if (Files.isRegularFile(path)) {
                Store store = GSON.fromJson(Files.readString(path), Store.class);
                waypoints.clear();
                if (store != null && store.waypoints != null) {
                    waypoints.addAll(store.waypoints);
                }
            }
        } catch (Exception error) {
            LOGGER.warn("Failed to load waypoints", error);
            SafeFiles.keepUnreadable(path());
        }
    }

    private void save() {
        try {
            Store store = new Store();
            store.waypoints = new ArrayList<>(waypoints);
            SafeFiles.write(path(), GSON.toJson(store));
        } catch (IOException error) {
            LOGGER.warn("Failed to save waypoints", error);
        }
    }

    private static Path path() {
        return FabricLoaderHolder.gameDir().resolve("config").resolve("saturn-waypoints.json");
    }

    /** Indirect holder keeps FabricLoader out of the static initializer path. */
    private static final class FabricLoaderHolder {
        static net.fabricmc.loader.api.FabricLoader loader() {
            return net.fabricmc.loader.api.FabricLoader.getInstance();
        }

        static java.nio.file.Path gameDir() {
            return loader().getGameDir();
        }
    }

    @Override
    protected void onDisable() {
        expanding = null;
        renderer.requestRelease();
    }
}
