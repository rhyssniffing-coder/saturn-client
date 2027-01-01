package dev.saturnclient.systems.modules.render;

import dev.saturnclient.utils.hud.HudPlacement;
import dev.saturnclient.systems.modules.client.StreamProofModule;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.IncomingPacketEvent;
import dev.saturnclient.mixin.EntityEventPacketAccessor;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;

/** Shown as "Kill Counter"; the class keeps its first name because that is the key in saved configs. */
public final class BrutalModule extends Module implements PlacedHudElement {
    private static final Identifier LOGO = SaturnClient.id("icons/saturn-mark.png");
    private static final long KILL_WINDOW = 5_000_000_000L;
    private static final float POP_TIME = 0.6f;
    private static final float FLASH_TIME = 0.5f;
    private static final float FLASH_ALPHA = 0.45f;
    private static final float LOGO_TIME = 1.1f;
    private static final float HEIGHT = 20;
    private static final float FONT_SIZE = 11;
    private static final float NUMBER_SIZE = 15;
    private static final float PADDING = 8;
    private static final String LABEL = "KILLS";
    private static int kills;
    /** Kills since your last death. */
    private static int streak;

    private final IntSetting size = addSetting(new IntSetting("Logo size", 45, 10, 100));
    private final IntSetting speed = addSetting(new IntSetting("Spin speed", 90, 0, 720));
    private final PercentSetting opacity = addSetting(new PercentSetting("Logo opacity", 35));
    private final ModeSetting logo = addSetting(new ModeSetting("Logo", "On a kill", "On a kill", "Always", "Off"));
    private final BooleanSetting counter = addSetting(new BooleanSetting("Kill counter", true));
    private final BooleanSetting showStreak = addSetting(new BooleanSetting("Show streak", true));
    private final BooleanSetting flashes = addSetting(new BooleanSetting("Flash on a kill", true));
    private final HudPlacement placement = new HudPlacement(0, 0.52f, false).withCenterSnap();
    private final Map<Integer, Long> attacked = new HashMap<>();
    private float sinceKill = LOGO_TIME;
    private final FrameClock clock = new FrameClock();
    private float angle;

    public BrutalModule() {
        super("Kill Counter", "Counts your kills since the game started and your streak since your last death, with a flash and a spinning Saturn for each one.", Category.RENDER);
    }

    @EventHandler(priority = 0)
    private void onAttack(AttackEvent event) {
        if (event.client().level != null && event.client().level.getEntity(event.entityId()) instanceof Player) {
            attacked.put(event.entityId(), System.nanoTime());
        }
    }

    @EventHandler(priority = 0)
    private void onIncomingPacket(IncomingPacketEvent event) {
        if (!(event.packet() instanceof ClientboundEntityEventPacket packet) || packet.getEventId() != EntityEvent.DEATH) {
            return;
        }
        Long time = attacked.remove(((EntityEventPacketAccessor) packet).saturn$entityId());
        if (time != null && System.nanoTime() - time <= KILL_WINDOW) {
            kills++;
            streak++;
            sinceKill = 0;
        }
    }

    @Override
    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!isEnabled() || client.player == null || client.level == null || client.gui.hud.isHidden() || StreamProofModule.hideHud()) {
            clock.reset();
            stopDragging();
            return;
        }
        float delta = clock.nextDelta();
        angle = (angle + speed.get() * delta) % 360;
        long now = System.nanoTime();
        attacked.values().removeIf(time -> now - time > KILL_WINDOW);
        sinceKill = Math.min(sinceKill + delta, LOGO_TIME);
        if (!client.player.isAlive()) streak = 0;

        float centerX = graphics.guiWidth() / 2f;
        float centerY = graphics.guiHeight() / 2f;
        var pose = graphics.pose();
        try (var renderer = new Renderer2D(graphics, TextRenderer.Font.INTER_MEDIUM)) {
            float flash = 1 - FrameClock.smoothStep(Math.min(sinceKill / FLASH_TIME, 1));
            if (flashes.get() && flash > 0) {
                int flashColor = SaturnStyle.alpha(SaturnStyle.mix(SaturnStyle.danger(), SaturnStyle.panelInset(), 0.7f),
                        Math.round(255 * FLASH_ALPHA * flash));
                renderer.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), flashColor);
            }
            float logoSize = graphics.guiHeight() * size.get() / 100f;
            float shown = switch (logo.get()) {
                case "Always" -> 1;
                case "Off" -> 0;
                default -> 1 - FrameClock.smoothStep(sinceKill / LOGO_TIME);
            };
            if (shown > 0.01f && opacity.get() > 0 && logoSize > 0) {
                pose.pushMatrix();
                try {
                    pose.translate(centerX, centerY);
                    pose.rotate((float) Math.toRadians(angle));
                    renderer.textures.icon(LOGO, -logoSize / 2, -logoSize / 2, logoSize,
                            SaturnStyle.alpha(SaturnStyle.ring(), Math.round(255 * shown * opacity.get() / 100f)));
                } finally {
                    pose.popMatrix();
                }
            }
        }
        if (counter.get()) drawCounter(client, graphics);
        else stopDragging();
    }

    private void drawCounter(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!HudPlacement.canDrag(client)) stopDragging();
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.scale(placement.renderScale(client));
        try (var renderer = new Renderer2D(graphics)) {
            String number = Integer.toString(kills);
            String run = showStreak.get() && streak > 1 ? "STREAK " + streak : "";
            float lean = HudStyle.lean(HEIGHT);
            float label = HudStyle.heavy(renderer, LABEL).measure(LABEL, FONT_SIZE).width() + PADDING * 2 + lean;
            float block = Math.max(HEIGHT, HudStyle.heavy(renderer, number).measure(number, NUMBER_SIZE).width() + PADDING * 2) + lean;
            float extra = run.isEmpty() ? 0 : HudStyle.heavy(renderer, run).measure(run, FONT_SIZE).width() + PADDING * 2 + lean;
            float gap = 2 - lean;
            float width = label + gap + block + (run.isEmpty() ? 0 : gap + extra);
            placement.updateAnchored(client, width, HEIGHT, HEIGHT);
            float x = placement.x();
            float y = placement.y();
            float pop = 1 + 0.25f * (1 - FrameClock.smoothStep(Math.min(sinceKill / POP_TIME, 1)));
            if (pop > 1) {
                pose.translate(x + width / 2, y + HEIGHT / 2);
                pose.scale(pop);
                pose.translate(-x - width / 2, -y - HEIGHT / 2);
            }
            int fill = SaturnStyle.mix(HudStyle.accent(), SaturnStyle.danger(), pop > 1 ? (pop - 1) * 4 : 0);
            HudStyle.solid(renderer, x, y, label, HEIGHT, HudStyle.dark());
            HudStyle.heavy(renderer, LABEL).centeredInBox(LABEL, x, y, label, HEIGHT, FONT_SIZE, SaturnStyle.text());
            HudStyle.solid(renderer, x + label + gap, y, block, HEIGHT, fill);
            HudStyle.heavy(renderer, number).centeredInBox(number, x + label + gap, y, block, HEIGHT, NUMBER_SIZE, HudStyle.on(fill));
            if (!run.isEmpty()) {
                float start = x + label + gap + block + gap;
                HudStyle.solid(renderer, start, y, extra, HEIGHT, HudStyle.dark());
                HudStyle.heavy(renderer, run).centeredInBox(run, start, y, extra, HEIGHT, FONT_SIZE, SaturnStyle.danger());
            }
        } finally {
            pose.popMatrix();
        }
    }

    @Override
    public HudPlacement placement() {
        return placement;
    }

    @Override
    public float cornerRadius() {
        return HudStyle.RADIUS;
    }

    @Override
    public boolean visibleForDragging() {
        return isEnabled() && counter.get();
    }

    @Override
    protected void onDisable() {
        stopDragging();
    }
}
