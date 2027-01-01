package dev.saturnclient.systems.modules.render;

import net.minecraft.world.level.material.MapColor;
import net.minecraft.resources.Identifier;
import net.minecraft.client.renderer.texture.DynamicTexture;
import java.util.LinkedHashMap;
import dev.saturnclient.SaturnClient;
import com.mojang.blaze3d.platform.NativeImage;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.renderer.HudPopAnimation;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.utils.hud.HudPlacement;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class MinimapModule extends Module implements PlacedHudElement {
    private static final int UNKNOWN_COLOR = 0xFF151515;
    private static final int FOG_COLOR = 0xCC080808;
    private static final int CHUNKS_PER_TICK = 8;
    /** About 1 KB each, so this stays near 4 MB. */
    private static final int MAX_CHUNKS = 4096;
    private static final int TEXTURE_SIZE = 160;
    private static final Identifier TEXTURE = SaturnClient.id("minimap");
    private static final Identifier ARROW = SaturnClient.id("icons/hud/arrow.png");
    private static final float FRAME = 9;
    private static final float PLATE_HEIGHT = 15;
    private static final float PLATE_WIDTH = 62;
    private static final String[] HEADINGS = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};

    private final IntSetting mapSize = addSetting(new IntSetting("Size", 96, 80, 160));
    private final IntSetting zoom = addSetting(new IntSetting("Blocks per pixel", 1, 1, 4));
    private final BooleanSetting round = addSetting(new BooleanSetting("Round", true));
    private final BooleanSetting northIndicator = addSetting(new BooleanSetting("North indicator", true));
    private final BooleanSetting chunkMemory = addSetting(new BooleanSetting("Chunk memory", true));
    private final BooleanSetting fogOfWar = addSetting(new BooleanSetting("Fog of war", true));
    private final BooleanSetting players = addSetting(new BooleanSetting("Players", true));
    private final BooleanSetting waypoints = addSetting(new BooleanSetting("Waypoints", true));
    private final BooleanSetting coordinates = addSetting(new BooleanSetting("Coordinates", true));
    private static final float COORDINATE_HEIGHT = 13;
    private final HudPlacement placement = new HudPlacement(0.01f, 0.08f, false);
    private final HudPopAnimation enablePop = new HudPopAnimation();

    private final Map<Long, int[]> chunkCache = new LinkedHashMap<>(256, 0.75f, true);
    private DynamicTexture texture;
    private int drawnSize;
    private final Set<Long> visitedChunks = new HashSet<>();
    private final BlockPos.MutableBlockPos samplePos = new BlockPos.MutableBlockPos();
    private String levelKey = "";
    private int scanIndex;

    public MinimapModule() {
        super("Minimap", "Shows a small map of the terrain around you with north, players and your waypoints.", Category.RENDER);
    }

    @Override
    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!isEnabled() && !enablePop.exiting()) {
            placement.clearSize();
            return;
        }
        if ((!isEnabled() && !enablePop.exiting()) || client.player == null || client.level == null || client.gui.hud.isHidden()) {
            return;
        }


        float scale = placement.renderScale(client);
        float size = mapSize.get();
        float height = size + PLATE_HEIGHT / 2 + (coordinates.get() ? COORDINATE_HEIGHT : 0);
        placement.update(client, size, height);

        var pose = graphics.pose();
        pose.pushMatrix();
        pose.scale(scale);
        try (var renderer = new Renderer2D(graphics)) {
            float x = placement.x();
            float y = placement.y();
            enablePop.apply(renderer, x, y, size, height, placement.touchedEdges());
            float radius = cornerRadius();
            float inner = size - FRAME * 2;
            drawFrame(renderer, x, y, size, radius);
            drawMap(renderer, x + FRAME, y + FRAME, inner, Math.max(0, radius - FRAME));
            drawMarks(client, renderer, x + size / 2f, y + size / 2f, inner);
            drawPlayer(client, renderer, x + size / 2f, y + size / 2f);
            if (northIndicator.get()) drawCompass(renderer, x, y, size);
            drawHeading(client, renderer, x + size / 2f, y + size - PLATE_HEIGHT / 2);
            if (coordinates.get()) {
                var at = client.player.blockPosition();
                String text = at.getX() + "  " + at.getY() + "  " + at.getZ();
                float fit = Math.min(1, (size - 4) / Math.max(1, renderer.text.measure(text, 10).width()));
                renderer.text.draw(text, x + size / 2f - renderer.text.measure(text, 10 * fit).width() / 2,
                        y + size + PLATE_HEIGHT / 2 + 1, 10 * fit, SaturnStyle.text(), true);
            }
        } finally {
            pose.popMatrix();
        }
    }

    @Override
    public void tick(Minecraft client) {
        if (!isEnabled() || client.player == null || client.level == null || client.gui.hud.isHidden()) return;
        refreshCache(client, CHUNKS_PER_TICK);
        paint(client);
    }

    /** Samples a bounded slice of the view; rendering only reads cached colours. */
    private void refreshCache(Minecraft client, int budget) {
        Level level = client.level;
        String key = level.dimension().identifier().toString();
        if (!key.equals(levelKey)) {
            levelKey = key;
            chunkCache.clear();
            visitedChunks.clear();
            scanIndex = 0;
        }
        if (budget <= 0) return;

        BlockPos center = client.player.blockPosition();
        int centerChunkX = center.getX() >> 4;
        int centerChunkZ = center.getZ() >> 4;
        int viewChunks = Math.max(2, (int) Math.ceil((mapSize.get() / 2f * zoom.get()) / 16f)) + 1;
        int diameter = viewChunks * 2 + 1;

        updateChunk(level, centerChunkX, centerChunkZ);
        for (int i = 1; i < budget; i++) {
            int idx = Math.floorMod(scanIndex++, diameter * diameter);
            int row = idx / diameter - viewChunks;
            int col = idx % diameter - viewChunks;
            updateChunk(level, centerChunkX + col, centerChunkZ + row);
        }

        var oldest = chunkCache.keySet().iterator();
        while (chunkCache.size() > MAX_CHUNKS && oldest.hasNext()) {
            visitedChunks.remove(oldest.next());
            oldest.remove();
        }
        if (!chunkMemory.get()) prune(centerChunkX, centerChunkZ, viewChunks);
    }

    private void updateChunk(Level level, int chunkX, int chunkZ) {
        long key = chunkKey(chunkX, chunkZ);
        if (!level.hasChunk(chunkX, chunkZ)) {
            if (!chunkMemory.get()) chunkCache.remove(key);
            return;
        }
        visitedChunks.add(key);
        int[] colors = chunkCache.computeIfAbsent(key, ignored -> new int[256]);
        int baseX = chunkX << 4;
        int baseZ = chunkZ << 4;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                colors[z * 16 + x] = sampleColor(level, baseX + x, baseZ + z);
            }
        }
    }

    private int sampleColor(Level level, int x, int z) {
        int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        samplePos.set(x, Math.max(level.dimensionType().minY(), y), z);
        BlockState state = level.getBlockState(samplePos);
        if (state.isAir()) return 0xFF101010;
        if (!state.getFluidState().isEmpty()) return 0xFF355FAF;

        var color = state.getMapColor(level, samplePos);
        if (color == MapColor.NONE) return 0xFF101010;
        // Like a vanilla map: slopes facing north are lit, the others are shaded.
        int north = level.hasChunk(x >> 4, z - 1 >> 4)
                ? level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z - 1) - 1 : y;
        return color.calculateARGBColor(y > north ? MapColor.Brightness.HIGH
                : y < north ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL);
    }

    /** Paints the view into one texture each tick, so a frame only draws a single quad. */
    private void paint(Minecraft client) {
        if (texture == null) {
            texture = new DynamicTexture(TEXTURE::toString, new NativeImage(TEXTURE_SIZE, TEXTURE_SIZE, true));
            client.getTextureManager().register(TEXTURE, texture);
        }
        int size = Math.min(mapSize.get(), TEXTURE_SIZE);
        int blocks = zoom.get();
        var center = client.player.blockPosition();
        boolean fog = fogOfWar.get();
        var image = texture.getPixels();
        long lastKey = 0;
        int[] chunk = null;
        boolean visited = false;
        boolean first = true;
        for (int py = 0; py < size; py++) {
            int worldZ = center.getZ() + (py - size / 2) * blocks;
            for (int px = 0; px < size; px++) {
                int worldX = center.getX() + (px - size / 2) * blocks;
                long key = chunkKey(worldX >> 4, worldZ >> 4);
                if (first || key != lastKey) {
                    first = false;
                    lastKey = key;
                    chunk = chunkCache.get(key);
                    visited = visitedChunks.contains(key);
                }
                image.setPixel(px, py, fog && !visited ? FOG_COLOR
                        : chunk == null ? UNKNOWN_COLOR : chunk[(worldZ & 15) * 16 + (worldX & 15)]);
            }
        }
        texture.upload();
        drawnSize = size;
    }

    private void drawMap(Renderer2D renderer, float x, float y, float size, float radius) {
        if (texture != null && drawnSize > 0) {
            float edge = drawnSize / (float) TEXTURE_SIZE;
            renderer.textures.roundedRegion(TEXTURE, x, y, size, size, radius, 0, 0, edge, edge, 0xFFFFFFFF);
        }
    }

    /** A thick dark bezel with tick marks, like a dive watch. */
    private static void drawFrame(Renderer2D renderer, float x, float y, float size, float radius) {
        renderer.sdf.roundedRect(x + 1.5f, y + 1.5f, size, size, radius, 0x58000000);
        renderer.sdf.roundedRect(x, y, size, size, radius, HudStyle.base());
        renderer.sdf.border(x, y, size, size, radius, 1.2f, HudStyle.accent());
        renderer.sdf.border(x + FRAME - 1, y + FRAME - 1, size - FRAME * 2 + 2, size - FRAME * 2 + 2, Math.max(0, radius - FRAME + 1), 1, 0x40FFFFFF);
        if (radius < size / 2 - 1) return;
        var pose = renderer.graphics().pose();
        for (int i = 0; i < 36; i++) {
            if (i % 9 == 0) continue;
            pose.pushMatrix();
            try {
                pose.translate(x + size / 2, y + size / 2);
                pose.rotate((float) Math.toRadians(i * 10));
                boolean big = i % 3 == 0;
                renderer.fill(-0.5f, -size / 2 + 2.5f, 1, big ? 4.5f : 2.5f, big ? HudStyle.accent() : 0x80FFFFFF, false);
            } finally {
                pose.popMatrix();
            }
        }
    }

    /** Waypoints beyond the map stay on its edge; players are only drawn where they are. */
    private void drawMarks(Minecraft client, Renderer2D renderer, float centerX, float centerY, float inner) {
        if (drawnSize <= 0) return;
        float perBlock = inner / drawnSize / zoom.get();
        var center = client.player.blockPosition();
        if (waypoints.get()) {
            for (var mark : WaypointsModule.marks()) {
                float dx = (float) (mark.x() - center.getX()) * perBlock;
                float dy = (float) (mark.z() - center.getZ()) * perBlock;
                float limit = inner / 2 - 4;
                float far = round.get() ? (float) Math.hypot(dx, dy) : Math.max(Math.abs(dx), Math.abs(dy));
                if (far > limit) {
                    dx *= limit / far;
                    dy *= limit / far;
                }
                int color = mark.death() ? SaturnStyle.danger() : HudStyle.accent();
                renderer.sdf.roundedRect(centerX + dx - 3.5f, centerY + dy - 3.5f, 7, 7, 1, 0xD0000000);
                renderer.sdf.roundedRect(centerX + dx - 2.5f, centerY + dy - 2.5f, 5, 5, 1, color);
            }
        }
        if (!players.get()) return;
        float partial = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        for (var player : client.level.players()) {
            if (player == client.player || !player.isAlive() || player.isSpectator() || player.isInvisibleTo(client.player)
                    || Targets.bot(player)) continue;
            var at = player.getPosition(partial);
            float dx = (float) (at.x - center.getX()) * perBlock;
            float dy = (float) (at.z - center.getZ()) * perBlock;
            float far = round.get() ? (float) Math.hypot(dx, dy) : Math.max(Math.abs(dx), Math.abs(dy));
            if (far > inner / 2 - 3) continue;
            int color = SaturnClient.FRIENDS.isFriend(player) ? SaturnStyle.good() : 0xFFFF5A5A;
            renderer.sdf.roundedRect(centerX + dx - 3, centerY + dy - 3, 6, 6, 3, 0xD0000000);
            renderer.sdf.roundedRect(centerX + dx - 2, centerY + dy - 2, 4, 4, 2, color);
        }
    }

    /** The map is north-up, so the arrow turns with the camera. */
    private void drawPlayer(Minecraft client, Renderer2D renderer, float x, float y) {
        var pose = renderer.graphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(x, y);
            pose.rotate((float) Math.toRadians(client.gameRenderer.mainCamera().yRot() + 180));
            renderer.textures.icon(ARROW, -6.5f, -6.5f, 13, 0xD0000000);
            renderer.textures.icon(ARROW, -5, -5, 10, 0xFFFFFFFF);
        } finally {
            pose.popMatrix();
        }
    }

    private void drawCompass(Renderer2D renderer, float x, float y, float size) {
        var heavy = renderer.text.withFont(TextRenderer.Font.HITMARKER);
        heavy.centeredInBox("N", x, y, size, FRAME + 0.5f, 8, HudStyle.accent());
        heavy.centeredInBox("W", x + 0.5f, y, FRAME, size, 7, SaturnStyle.text());
        heavy.centeredInBox("E", x + size - FRAME - 0.5f, y, FRAME, size, 7, SaturnStyle.text());
    }

    /** Which way you face, on a slab across the lower edge. */
    private static void drawHeading(Minecraft client, Renderer2D renderer, float centerX, float top) {
        float yaw = Math.floorMod(Math.round(client.gameRenderer.mainCamera().yRot()), 360);
        String heading = HEADINGS[Math.round(yaw / 45) % HEADINGS.length];
        int degrees = Math.floorMod(Math.round(yaw) + 180, 360);
        int accent = SaturnStyle.accent();
        float left = centerX - PLATE_WIDTH / 2;
        HudStyle.solid(renderer, left, top, PLATE_WIDTH, PLATE_HEIGHT, accent);
        var heavy = renderer.text.withFont(TextRenderer.Font.HITMARKER);
        heavy.centeredInBox(heading + "  " + degrees, left, top, PLATE_WIDTH, PLATE_HEIGHT, 10.5f, HudStyle.on(accent));
    }

    private void prune(int centerChunkX, int centerChunkZ, int range) {
        chunkCache.keySet().removeIf(key -> !isNear(centerChunkX, centerChunkZ, chunkX(key), chunkZ(key), range));
        visitedChunks.removeIf(key -> !isNear(centerChunkX, centerChunkZ, chunkX(key), chunkZ(key), range));
    }

    private static boolean isNear(int cx, int cz, int x, int z, int range) {
        return Math.abs(cx - x) <= range && Math.abs(cz - z) <= range;
    }

    private static long chunkKey(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    private static int chunkX(long key) {
        return (int) (key >> 32);
    }

    private static int chunkZ(long key) {
        return (int) key;
    }

    @Override
    public HudPlacement placement() {
        return placement;
    }

    @Override
    public float cornerRadius() {
        return round.get() ? mapSize.get() / 2f : HudStyle.RADIUS;
    }

    @Override
    protected void onEnable() {
        enablePop.reset();
    }

    @Override
    protected void onDisable() {
        enablePop.close();
    }

    @EventHandler(priority = 12)
    private void onOverlayRender(OverlayRenderEvent event) {
        render(event.client(), event.graphics());
    }
}
