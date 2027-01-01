package dev.saturnclient.systems.modules.render;

import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.HudPopAnimation;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.SpringAnimation;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.hud.HudPlacement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.level.Level;

import java.util.ArrayList;

public final class CoordinatesHudModule extends Module implements PlacedHudElement {
    private static final String[] DIRECTIONS = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
    private static final double NETHER_SCALE = 8;
    private static final float HEIGHT = 20;
    private static final float ROW_GAP = 2;
    private static final float ROW_HEIGHT = 15;
    private static final float LEAN = HudStyle.lean(HEIGHT);
    private static final float HEAD_WIDTH = 30;
    private static final float FONT_SIZE = 12;
    private static final float SMALL_SIZE = 9;
    private static final float PADDING = 7;
    private final BooleanSetting direction = addSetting(new BooleanSetting("Direction", true));
    private final BooleanSetting other = addSetting(new BooleanSetting("Nether and Overworld", true));
    private final BooleanSetting biome = addSetting(new BooleanSetting("Biome", false));
    private final HudPlacement placement = new HudPlacement(0, 0.93f, false).withCenterSnap();
    private final SpringAnimation visibility = new SpringAnimation();
    private final SpringAnimation widthMotion = new SpringAnimation();
    private final FrameClock clock = new FrameClock();

    public CoordinatesHudModule() {
        super("Coordinates", "Shows where you are, which way you look and the matching place in the other dimension.", Category.RENDER);
    }

    @Override
    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!isEnabled() && visibility.value() == 0 || client.player == null || client.level == null || client.gui.hud.isHidden()) {
            hide();
            return;
        }
        if (!HudPlacement.canDrag(client) || !isEnabled()) stopDragging();
        float delta = clock.nextDelta();
        float reveal = Math.clamp(visibility.update(isEnabled() ? 1 : 0, 20, 0.85f, delta), 0, 1);
        if (!isEnabled() && reveal <= 0.001f) {
            hide();
            return;
        }
        var player = client.player;
        String place = player.getBlockX() + "   " + player.getBlockY() + "   " + player.getBlockZ();
        String facing = DIRECTIONS[Mth.floor(Mth.positiveModulo(player.getYRot() + 22.5f, 360) / 45)];
        var details = new ArrayList<String>();
        if (other.get()) addOther(details, player, client.level);
        if (biome.get()) {
            client.level.getBiome(player.blockPosition()).unwrapKey()
                    .ifPresent(key -> details.add(HudStyle.caps(Component
                            .translatable(Util.makeDescriptionId("biome", key.identifier())).getString())));
        }
        String detail = String.join("   ", details);
        float head = direction.get() ? HEAD_WIDTH : 6;
        float height = detail.isEmpty() ? HEIGHT : HEIGHT + ROW_GAP + ROW_HEIGHT;
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.scale(placement.renderScale(client));
        try (var renderer = new Renderer2D(graphics, TextRenderer.Font.HITMARKER)) {
            var small = HudStyle.heavy(renderer, detail);
            float placeWidth = renderer.text.measure(place, FONT_SIZE).width() + PADDING * 2 + LEAN;
            float detailWidth = detail.isEmpty() ? 0 : small.measure(detail, SMALL_SIZE).width() + PADDING * 2 + HudStyle.lean(ROW_HEIGHT);
            float targetWidth = Math.max(head + placeWidth, detailWidth);
            if (widthMotion.value() == 0) widthMotion.reset(targetWidth);
            float width = widthMotion.update(targetWidth, 26, 1, delta);
            placement.updateAnchored(client, width, height, height);
            float x = placement.x(), y = placement.y();
            renderer.opacity(reveal);
            HudPopAnimation.pop(pose, reveal, x, y, width, height, placement.touchedEdges());
            float left = placement.alignLeft() ? x : x + width - head - placeWidth;
            HudStyle.solid(renderer, left + head - LEAN, y, placeWidth + LEAN, HEIGHT, HudStyle.dark());
            int accent = SaturnStyle.accent();
            HudStyle.slab(renderer, left, y, head + LEAN - 2, HEIGHT, accent);
            if (direction.get()) renderer.text.centeredInBox(facing, left, y, head + LEAN - 2, HEIGHT, FONT_SIZE, HudStyle.on(accent));
            renderer.text.draw(place, left + head + PADDING, renderer.text.topInBox(y, HEIGHT, FONT_SIZE), FONT_SIZE, SaturnStyle.text());
            if (!detail.isEmpty()) {
                float detailX = placement.alignLeft() ? x : x + width - detailWidth;
                float detailY = y + HEIGHT + ROW_GAP;
                HudStyle.solid(renderer, detailX, detailY, detailWidth, ROW_HEIGHT, HudStyle.dark());
                small.draw(detail, detailX + PADDING + HudStyle.lean(ROW_HEIGHT) / 2, small.topInBox(detailY, ROW_HEIGHT, SMALL_SIZE), SMALL_SIZE,
                        HudStyle.caption());
            }
        } finally {
            pose.popMatrix();
        }
    }

    private static void addOther(ArrayList<String> details, LocalPlayer player, Level level) {
        boolean nether = level.dimension() == Level.NETHER;
        if (!nether && level.dimension() != Level.OVERWORLD) return;
        double scale = nether ? NETHER_SCALE : 1 / NETHER_SCALE;
        details.add((nether ? "OVERWORLD   " : "NETHER   ") + Mth.floor(player.getX() * scale) + "   " + Mth.floor(player.getZ() * scale));
    }

    private void hide() {
        visibility.reset(0);
        widthMotion.reset(0);
        placement.clearSize();
        stopDragging();
        clock.reset();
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
