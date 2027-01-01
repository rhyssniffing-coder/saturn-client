package dev.saturnclient.systems.modules.render;

import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.HudPopAnimation;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.PixelSnap;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.SpringAnimation;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.hud.HudPlacement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** A row of leaning tiles, each with an item, a short text and a colour that fills the tile. */
abstract class ItemTilesHud extends Module implements PlacedHudElement {
    private static final float TILE_WIDTH = 42;
    private static final float TILE_HEIGHT = 40;
    private static final float LEAN = HudStyle.lean(TILE_HEIGHT);
    private static final float STEP = TILE_WIDTH - LEAN + 3;
    private static final float ICON_SIZE = 16;
    private static final float FONT_SIZE = 9.5f;
    private static final float EMPTY_HEIGHT = 18;
    private final HudPlacement placement;
    private final String empty;
    private final SpringAnimation visibility = new SpringAnimation();
    private final SpringAnimation widthMotion = new SpringAnimation();
    private final FrameClock clock = new FrameClock();
    private List<Tile> shown = List.of();

    /** Filled runs from 0 to 1. */
    record Tile(ItemStack item, String text, float filled, int tint, boolean warns) {
    }

    ItemTilesHud(String name, String description, String empty, float x, float y) {
        super(name, description, Category.RENDER);
        this.empty = empty;
        placement = new HudPlacement(x, y, false).withCenterSnap();
    }

    abstract List<Tile> tiles(Minecraft client);

    @Override
    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!isEnabled() && visibility.value() == 0 || client.player == null || client.level == null || client.gui.hud.isHidden()) {
            hide();
            return;
        }
        boolean chat = HudPlacement.canDrag(client);
        if (!chat || !isEnabled()) stopDragging();
        float delta = clock.nextDelta();
        var tiles = isEnabled() ? tiles(client) : List.<Tile>of();
        boolean showing = isEnabled() && (chat || !tiles.isEmpty());
        // While it fades out the last tiles stay, so the box does not turn into an empty one first.
        if (showing) shown = tiles;
        float reveal = Math.clamp(visibility.update(showing ? 1 : 0, 20, 0.85f, delta), 0, 1);
        if (!showing && reveal <= 0.001f) {
            hide();
            return;
        }
        float targetHeight = shown.isEmpty() ? EMPTY_HEIGHT : TILE_HEIGHT;
        var pose = graphics.pose();
        pose.pushMatrix();
        float scale = placement.renderScale(client);
        pose.scale(scale);
        try {
            float x, y;
            try (var renderer = new Renderer2D(graphics, TextRenderer.Font.HITMARKER)) {
                float targetWidth = shown.isEmpty() ? HudStyle.emptyWidth(renderer, empty, EMPTY_HEIGHT) : shown.size() * STEP + LEAN - 3;
                if (widthMotion.value() == 0) widthMotion.reset(targetWidth);
                float width = widthMotion.update(targetWidth, 26, 1, delta);
                placement.updateAnchored(client, width, targetHeight, targetHeight);
                x = placement.x();
                y = placement.y();
                HudPopAnimation.pop(pose, reveal, x, y, width, targetHeight, placement.touchedEdges());
                renderer.opacity(reveal);
                if (shown.isEmpty()) HudStyle.empty(renderer, empty, x, y, EMPTY_HEIGHT);
                for (int i = 0; i < shown.size(); i++) draw(renderer, shown.get(i), x + i * STEP, y);
            }
            float grow = FrameClock.smoothStep(Math.clamp((reveal - 0.25f) / 0.75f, 0, 1));
            if (grow <= 0.01f || shown.isEmpty()) return;
            graphics.nextStratum();
            for (int i = 0; i < shown.size(); i++) {
                float itemX = x + i * STEP + TILE_WIDTH / 2 - ICON_SIZE / 2 + 1.5f;
                float itemY = y + 5;
                if (grow >= 0.999f) {
                    PixelSnap.push(graphics, itemX, itemY, ICON_SIZE);
                } else {
                    pose.pushMatrix();
                    pose.translate(itemX + ICON_SIZE / 2, itemY + ICON_SIZE / 2);
                    pose.scale(grow * PixelSnap.ratio(scale, ICON_SIZE));
                    pose.translate(-ICON_SIZE / 2, -ICON_SIZE / 2);
                }
                graphics.item(client.player, shown.get(i).item(), 0, 0, i);
                pose.popMatrix();
            }
        } finally {
            pose.popMatrix();
        }
    }

    private static void draw(Renderer2D renderer, Tile tile, float x, float y) {
        HudStyle.solid(renderer, x, y, TILE_WIDTH, TILE_HEIGHT, HudStyle.dark());
        float filled = TILE_HEIGHT * Math.clamp(tile.filled(), 0, 1);
        if (filled > 0.5f) {
            HudStyle.slab(renderer, x, y + TILE_HEIGHT - filled, TILE_WIDTH - LEAN + HudStyle.lean(filled), filled,
                    SaturnStyle.alpha(tile.tint(), 0x5C));
        }
        HudStyle.slab(renderer, x, y + TILE_HEIGHT - 2, TILE_WIDTH - LEAN + HudStyle.lean(2), 2, tile.tint());
        float middle = x + (TILE_WIDTH - LEAN) / 2 + HudStyle.lean(10);
        renderer.text.draw(tile.text(), middle - renderer.text.measure(tile.text(), FONT_SIZE).width() / 2,
                renderer.text.topInBox(y + 23, 14, FONT_SIZE), FONT_SIZE, tile.warns() ? HudStyle.readable(SaturnStyle.danger()) : 0xFFFFFFFF);
    }

    private void hide() {
        visibility.reset(0);
        widthMotion.reset(0);
        placement.clearSize();
        stopDragging();
        clock.reset();
        shown = List.of();
    }

    @Override
    public float cornerRadius() {
        return HudStyle.RADIUS;
    }

    @Override
    public HudPlacement placement() {
        return placement;
    }

    @Override
    public boolean visibleForDragging() {
        return isEnabled() && visibility.value() > 0.001f;
    }

    @Override
    protected void onEnable() {
        visibility.reset(0);
        widthMotion.reset(0);
        clock.reset();
    }

    @Override
    protected void onDisable() {
        stopDragging();
    }
}
