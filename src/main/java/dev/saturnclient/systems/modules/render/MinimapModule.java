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
    private static final int UNKNOWN_COLOR = 0xFF151515;
    private static final int FOG_COLOR = 0xCC080808;
    private static final int CHUNKS_PER_TICK = 8;
    private static final int CHUNKS_PER_FRAME = 2;

    private final IntSetting mapSize = addSetting(new IntSetting("Size", 96, 80, 160));
    private final IntSetting zoom = addSetting(new IntSetting("Zoom", 1, 1, 4));
    private final BooleanSetting northIndicator = addSetting(new BooleanSetting("North indicator", true));
    private final BooleanSetting chunkMemory = addSetting(new BooleanSetting("Chunk memory", true));
    private final BooleanSetting fogOfWar = addSetting(new BooleanSetting("Fog of war", true));
    private final HudPlacement placement = new HudPlacement(0.01f, 0.08f, false);
    private final HudPopAnimation enablePop = new HudPopAnimation();

    private final Map<Long, int[]> chunkCache = new HashMap<>();
    private final Set<Long> visitedChunks = new HashSet<>();
    private final BlockPos.MutableBlockPos samplePos = new BlockPos.MutableBlockPos();
    private String levelKey = "";
    private int scanIndex;

    public MinimapModule() {
        super("Minimap", "Shows a cached local minimap with north indicator, chunk memory and fog of war.", Category.RENDER);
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

        if (isEnabled()) refreshCache(client, CHUNKS_PER_FRAME);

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

    @Override
    public void tick(Minecraft client) {
        if (!isEnabled() || client.player == null || client.level == null || client.gui.hud.isHidden()) return;
        refreshCache(client, CHUNKS_PER_TICK);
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
        boolean fog = fogOfWar.get();

        for (int py = 0; py < half * 2; py++) {
            for (int px = 0; px < half * 2; px++) {
                int worldX = centerX + Math.round((px - center) * zoomValue);
                int worldZ = centerZ + Math.round((py - center) * zoomValue);
                long ck = chunkKey(worldX >> 4, worldZ >> 4);
                int color = UNKNOWN_COLOR;
                if (fog && !visitedChunks.contains(ck)) {
                    color = FOG_COLOR;
                } else {
                    int[] chunk = chunkCache.get(ck);
                    if (chunk != null) color = chunk[(worldZ & 15) * 16 + (worldX & 15)];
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
