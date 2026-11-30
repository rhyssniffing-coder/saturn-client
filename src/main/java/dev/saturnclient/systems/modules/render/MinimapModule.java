package dev.saturnclient.systems.modules.render;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.renderer.Glass;
import dev.saturnclient.renderer.HudPopAnimation;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.ThemeColors;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.hud.HudPlacement;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class MinimapModule extends Module implements PlacedHudElement {
    private static final int SAMPLE_RADIUS = 64;
    private static final int SAMPLE_SIZE = SAMPLE_RADIUS * 2 + 1;

    private final IntSetting mapSize = addSetting(new IntSetting("Size", 120, 80, 220));
    private final IntSetting zoom = addSetting(new IntSetting("Zoom", 2, 1, 4));
    private final BooleanSetting northIndicator = addSetting(new BooleanSetting("North indicator", true));
    private final BooleanSetting chunkMemory = addSetting(new BooleanSetting("Chunk memory", true));
    private final BooleanSetting fogOfWar = addSetting(new BooleanSetting("Fog of war", true));
    private final HudPlacement placement = new HudPlacement(0.01f, 0.08f, false);
    private final HudPopAnimation enablePop = new HudPopAnimation();

    private final Map<Long, int[]> chunkCache = new HashMap<>();
    private final Set<Long> visitedChunks = new HashSet<>();
    private String levelKey = "";
    private int scanIndex;

    public MinimapModule() {
        super("Minimap", "Shows a local minimap with north indicator, chunk memory and fog of war.", Category.RENDER);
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

        updateCache(client);

        float scale = placement.renderScale(client);
        float size = mapSize.get();
        placement.update(client, size, size);

        var pose = graphics.pose();
        pose.pushMatrix();
        pose.scale(scale);
        try (var renderer = new Renderer2D(graphics)) {
            float x = placement.x();
            float y = placement.y();
            enablePop.apply(renderer, x, y, size, size, placement.touchedEdges());
            renderer.blur.frostedGlass(renderer, Glass.HUD, x, y, size, size, 8, ThemeColors.hudPanel(), placement.touchedEdges());
            drawMap(client, renderer, x, y, size);
            drawPlayer(renderer, x + size / 2f, y + size / 2f);
            if (northIndicator.get()) drawNorth(client, renderer, x, y, size);
        } finally {
            pose.popMatrix();
        }
    }

    private void updateCache(Minecraft client) {
        Level level = client.level;
        String key = level.dimension().identifier().toString();
        if (!key.equals(levelKey)) {
            levelKey = key;
            chunkCache.clear();
            visitedChunks.clear();
            scanIndex = 0;
        }

        BlockPos center = client.player.blockPosition();
        int centerChunkX = center.getX() >> 4;
        int centerChunkZ = center.getZ() >> 4;
        int viewChunks = Math.max(2, (int) Math.ceil((mapSize.get() / 2f * zoom.get()) / 16f)) + 1;
        for (int dx = -viewChunks; dx <= viewChunks; dx++) {
            for (int dz = -viewChunks; dz <= viewChunks; dz++) {
                int cx = centerChunkX + dx;
                int cz = centerChunkZ + dz;
                visitedChunks.add(chunkKey(cx, cz));
                if (chunkMemory.get() || !fogOfWar.get() || isNear(centerChunkX, centerChunkZ, cx, cz, viewChunks)) {
                    updateChunk(level, cx, cz);
                }
            }
        }

        // Incremental refresh for visible chunks to keep cost bounded.
        int updates = 2;
        for (int i = 0; i < updates; i++) {
            int total = (viewChunks * 2 + 1) * (viewChunks * 2 + 1);
            int idx = scanIndex++ % Math.max(1, total);
            int row = idx / (viewChunks * 2 + 1) - viewChunks;
            int col = idx % (viewChunks * 2 + 1) - viewChunks;
            updateChunk(level, centerChunkX + col, centerChunkZ + row);
        }
    }

    private void updateChunk(Level level, int chunkX, int chunkZ) {
        long key = chunkKey(chunkX, chunkZ);
        if (!level.hasChunk(chunkX, chunkZ)) {
            if (!chunkMemory.get()) chunkCache.remove(key);
            return;
        }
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
        BlockPos pos = new BlockPos(x, Math.max(level.dimensionType().minY(), y), z);
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) return 0xFF101010;
        if (!state.getFluidState().isEmpty()) return 0xFF355FAF;

        String id = state.getBlock().getDescriptionId();
        if (id.contains("grass") || id.contains("leaves") || id.contains("vine") || id.contains("moss")) return 0xFF4E8A4A;
        if (id.contains("water")) return 0xFF355FAF;
        if (id.contains("sand") || id.contains("dirt") || id.contains("gravel")) return 0xFFBDAA74;
        if (id.contains("stone") || id.contains("deepslate") || id.contains("ore")) return 0xFF707070;
        if (id.contains("snow") || id.contains("ice")) return 0xFFD7E3EF;
        if (id.contains("wood") || id.contains("log") || id.contains("plank")) return 0xFF8A6846;

        int shade = Mth.clamp(80 + (y - 64) / 2, 40, 170);
        return 0xFF000000 | (shade << 16) | ((shade + 8) << 8) | shade;
    }

    private void drawMap(Minecraft client, Renderer2D renderer, float x, float y, float size) {
        int zoomValue = zoom.get();
        float center = size / 2f;
        BlockPos playerPos = client.player.blockPosition();
        int centerX = playerPos.getX();
        int centerZ = playerPos.getZ();
        int half = Math.round(center);
        int fogColor = 0xCC080808;

        for (int py = 0; py < half * 2; py++) {
            for (int px = 0; px < half * 2; px++) {
                int worldX = centerX + Math.round((px - center) * zoomValue);
                int worldZ = centerZ + Math.round((py - center) * zoomValue);
                int chunkX = worldX >> 4;
                int chunkZ = worldZ >> 4;
                long ck = chunkKey(chunkX, chunkZ);
                boolean visited = visitedChunks.contains(ck);
                if (fogOfWar.get() && !visited) {
                    renderer.fill(x + px, y + py, 1, 1, fogColor);
                    continue;
                }
                int[] chunk = chunkCache.get(ck);
                int color = 0xFF151515;
                if (chunk != null) {
                    int lx = worldX & 15;
                    int lz = worldZ & 15;
                    color = chunk[lz * 16 + lx];
                } else if (!visited) {
                    color = fogColor;
                }
                renderer.fill(x + px, y + py, 1, 1, color);
            }
        }

        // Border
        renderer.sdf.border(x, y, size, size, 8, 1, SaturnStyle.borderSoft());
    }

    private void drawPlayer(Renderer2D renderer, float x, float y) {
        renderer.fill(x - 2, y - 2, 4, 4, 0xFFFFFFFF);
        renderer.fill(x - 1, y - 1, 2, 2, 0xFF202020);
    }

    private void drawNorth(Minecraft client, Renderer2D renderer, float x, float y, float size) {
        float yaw = client.gameRenderer.mainCamera().yRot();
        double radians = Math.toRadians(yaw);
        float center = size / 2f;
        // Map is north-up: north indicator stays at top.
        float northX = x + center;
        float northY = y + 6;
        renderer.text.draw("N", northX - renderer.text.measure("N", 12).width() / 2f, northY, 12, 0xFFFF6666, true);
        // Facing marker on minimap edge.
        float fx = x + center + (float) Math.sin(radians) * (center - 6);
        float fy = y + center - (float) Math.cos(radians) * (center - 6);
        renderer.fill(fx - 2, fy - 2, 4, 4, 0xFFFFFFFF);
    }

    private static boolean isNear(int cx, int cz, int x, int z, int range) {
        return Math.abs(cx - x) <= range && Math.abs(cz - z) <= range;
    }

    private static long chunkKey(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    @Override
    public HudPlacement placement() {
        return placement;
    }

    @Override
    public float cornerRadius() {
        return 8;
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
