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
import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.StringSetting;
import net.minecraft.resources.Identifier;
import java.util.regex.Pattern;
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
    private static final float ARROW_LABEL_SIZE = 10;
    private static WaypointsModule instance;

    private final BindSetting createBind = addSetting(new BindSetting("Create bind"));
    private final BooleanSetting labels = addSetting(new BooleanSetting("Labels", true));
    private final BooleanSetting arrows = addSetting(new BooleanSetting("Off-screen arrows", true));
    private final BooleanSetting deaths = addSetting(new BooleanSetting("Mark your deaths", true));
    private final IntSetting reach = addSetting(new IntSetting("Show within", 0, 0, 5000) {
        @Override
        protected String formatValue(int value) {
            return value == 0 ? "Any distance" : value + " blocks";
        }
    });
    private final BooleanSetting fill = addSetting(new BooleanSetting("Fill", true));
    private final BooleanSetting glow = addSetting(new BooleanSetting("Glow", true));
    private final BooleanSetting pulse = addSetting(new BooleanSetting("Pulse", true));
    private final ActionSetting clearAll = addSetting(new ActionSetting("Clear all", this::clearAll));
    private final StringSetting newName = addSetting(new StringSetting("New waypoint name", ""));
    private final StringSetting newPlace = addSetting(new StringSetting("New waypoint place", ""));
    private final ActionSetting add = addSetting(new ActionSetting("Add waypoint", this::addTyped));
    private static final Pattern NUMBER = Pattern.compile("-?\\d{1,8}");
    private static final Identifier ARROW = SaturnClient.id("icons/hud/arrow.png");
    private static final String DEATH = "Last death";
    private static final float EDGE_MARGIN = 34;
    private boolean wasDead;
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
        super("Waypoints", "Marks spots with a box, name and distance. Hold the create key to mark several blocks, or sneak with it to delete. You can also type a name and place below.", Category.RENDER);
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
        addWaypoint("Chat " + x + " " + z, x, y, z);
    }

    /** One spot for other HUD elements to draw. */
    public record Mark(String name, double x, double y, double z, boolean death) {
    }

    /** The waypoints of the world you are in, or none while the module is off. */
    public static List<Mark> marks() {
        if (instance == null || !instance.isEnabled()) return List.of();
        instance.load();
        var marks = new ArrayList<Mark>();
        for (Waypoint waypoint : instance.waypoints) {
            if (!instance.here(waypoint)) continue;
            marks.add(new Mark(waypoint.name, (waypoint.minX + waypoint.maxX + 1) / 2.0, waypoint.maxY + 1,
                    (waypoint.minZ + waypoint.maxZ + 1) / 2.0, DEATH.equals(waypoint.name)));
        }
        return marks;
    }

    /** "x y z" or "x z"; with nothing typed it marks the spot you stand on. */
    private void addTyped() {
        var client = Minecraft.getInstance();
        if (client.player == null || client.level == null) return;
        var numbers = new ArrayList<Integer>();
        var matcher = NUMBER.matcher(newPlace.get());
        while (matcher.find()) numbers.add(Integer.parseInt(matcher.group()));
        BlockPos here = client.player.blockPosition();
        BlockPos pos;
        if (newPlace.get().isBlank()) pos = here;
        else if (numbers.size() == 2) pos = new BlockPos(numbers.get(0), here.getY(), numbers.get(1));
        else if (numbers.size() == 3) pos = new BlockPos(numbers.get(0), numbers.get(1), numbers.get(2));
        else {
            notify(client, "Write the place as x y z or x z, or leave it empty for where you stand");
            return;
        }
        load();
        String name = newName.get().isBlank() ? nextName() : newName.get().strip();
        addWaypoint(name.length() > 40 ? name.substring(0, 40) : name, pos.getX(), pos.getY(), pos.getZ());
        notify(client, name + " saved at " + pos.getX() + " " + pos.getY() + " " + pos.getZ());
        newName.setValue("");
        newPlace.setValue("");
    }

    /** Adds a one-block waypoint, or moves the one with that name in this world. */
    private static void addWaypoint(String name, int x, int y, int z) {
        if (instance == null) {
            return;
        }
        instance.load();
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
        boolean dead = client.player.isDeadOrDying();
        if (dead && !wasDead && deaths.get()) {
            addWaypoint(DEATH, client.player.getBlockX(), client.player.getBlockY(), client.player.getBlockZ());
        }
        wasDead = dead;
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
                if (!projected.isFinite() || tooFar(waypoint, client)) continue;
                String label = waypoint.name + "  " + Math.round(anchor.distanceTo(client.player.position())) + "m";
                float x = (projected.x / projected.w + 1) * viewportWidth / 2;
                float y = (1 - projected.y / projected.w) * viewportHeight / 2;
                if (projected.w <= 0.001f || x < 0 || x > viewportWidth || y < 0 || y > viewportHeight) {
                    if (arrows.get()) drawArrow(text, label, projected, viewportWidth, viewportHeight, DEATH.equals(waypoint.name));
                    continue;
                }
                text.text.draw(label, x - text.text.measure(label, LABEL_SIZE).width() / 2,
                        y - text.text.lineHeight(LABEL_SIZE), LABEL_SIZE, SaturnStyle.text(), true);
            }
        } finally {
            pose.popMatrix();
        }
    }

    private boolean tooFar(Waypoint waypoint, Minecraft client) {
        if (reach.get() == 0) return false;
        double x = (waypoint.minX + waypoint.maxX + 1) / 2.0 - client.player.getX();
        double z = (waypoint.minZ + waypoint.maxZ + 1) / 2.0 - client.player.getZ();
        return x * x + z * z > (double) reach.get() * reach.get();
    }

    /** An arrow near the edge of the screen, pointing where you would have to turn. */
    private static void drawArrow(Renderer2D renderer, String label, Vector4f projected, float width, float height, boolean death) {
        // Behind the camera both directions come out mirrored.
        float side = projected.w < 0 ? -1 : 1;
        float dx = projected.x * side * width, dy = -projected.y * side * height;
        if (projected.w < 0 && Math.abs(dx) < width * 0.05f) dx = width * 0.05f;
        float length = (float) Math.hypot(dx, dy);
        if (length < 1.0e-4f) return;
        dx /= length;
        dy /= length;
        float halfX = width / 2 - EDGE_MARGIN, halfY = height / 2 - EDGE_MARGIN;
        float stretch = Math.min(halfX / Math.max(1.0e-4f, Math.abs(dx)), halfY / Math.max(1.0e-4f, Math.abs(dy)));
        float x = width / 2 + dx * stretch, y = height / 2 + dy * stretch;
        int color = death ? SaturnStyle.danger() : SaturnStyle.accent();
        var pose = renderer.graphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(x, y);
            pose.rotate((float) Math.atan2(dx, -dy));
            renderer.textures.icon(ARROW, -6, -6, 12, color);
        } finally {
            pose.popMatrix();
        }
        float labelWidth = renderer.text.measure(label, ARROW_LABEL_SIZE).width();
        float labelX = Math.clamp(x - labelWidth / 2, 4, Math.max(4, width - labelWidth - 4));
        renderer.text.draw(label, labelX, dy > 0.5f ? y - 20 : y + 9, ARROW_LABEL_SIZE, SaturnStyle.alpha(SaturnStyle.text(), 0xD0), true);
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
            if (!here(waypoint) || tooFar(waypoint, Minecraft.getInstance())) {
                continue;
            }
            boolean building = waypoint == expanding;
            float wave2 = pulse.get() ? 0.7f + 0.3f * wave : 1f;
            int tint = DEATH.equals(waypoint.name) ? SaturnStyle.danger() : accent;
            int fillColor = (int) ((building ? 0x66 : 0x44) * wave2) << 24 | (tint & 0x00FFFFFF);
            int edgeColor = (building ? 0xFF : 0xC0) << 24 | (tint & 0x00FFFFFF);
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
