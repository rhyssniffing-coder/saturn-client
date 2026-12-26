package dev.saturnclient.systems.modules.render;

import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import dev.saturnclient.events.IncomingPacketEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.settings.SecondsSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.client.StreamProofModule;
import dev.saturnclient.utils.hud.HudPlacement;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/** Floating world-projected damage, crit, and heal popups inside compact Saturn glass capsules. */
public final class DamagePopupsModule extends Module {
    private static final int MAX_POPUPS = 36;
    private static final float BASE_FONT_SIZE = 9.5f;

    private final BooleanSetting playersOnly = addSetting(new BooleanSetting("Players only", true));
    private final BooleanSetting showHeals = addSetting(new BooleanSetting("Show heals", true));
    private final BooleanSetting throughWalls = addSetting(new BooleanSetting("Through walls", false));
    private final SecondsSetting duration = addSetting(new SecondsSetting("Duration", 10, 3, 25));
    private final PercentSetting scale = addSetting(new PercentSetting("Scale", 100));

    private final Map<Integer, Float> lastHealth = new HashMap<>();
    private final Map<Integer, Float> nextHealth = new HashMap<>();
    private final List<Popup> popups = new ArrayList<>();
    private final Random random = new Random();
    /** Entities the server just showed crit particles on, with the time it did. */
    private final Map<Integer, Long> critted = new HashMap<>();
    private static final long CRIT_WINDOW = 400_000_000L;
    private ClientLevel lastLevel;

    private record Popup(double x, double y, double z, double vx, double vz, float delta, boolean crit, long spawnNanos) {
    }

    public DamagePopupsModule() {
        super("Damage Popups", "Shows floating damage, crit and heal numbers above entities when their health changes.", Category.RENDER);
    }

    @Override
    protected void onDisable() {
        clear();
    }

    private void clear() {
        lastHealth.clear();
        nextHealth.clear();
        popups.clear();
        critted.clear();
        lastLevel = null;
    }

    @EventHandler(priority = 90)
    private void onPreTick(PreTickEvent event) {
        if (!isEnabled()) return;
        var client = event.client();
        if (client.player == null || client.level == null) {
            clear();
            return;
        }
        if (lastLevel != client.level) {
            clear();
            lastLevel = client.level;
        }
        nextHealth.clear();
        long now = System.nanoTime();
        critted.values().removeIf(time -> now - time > CRIT_WINDOW);
        for (var entity : client.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || entity == client.player || !living.isAlive()) continue;
            if (playersOnly.get() && !(entity instanceof Player)) continue;
            if (client.player.distanceToSqr(entity) > 36.0 * 36.0) continue;
            if (!throughWalls.get() && !client.player.hasLineOfSight(entity)) continue;

            float hp = living.getHealth() + living.getAbsorptionAmount();
            Float previous = lastHealth.get(entity.getId());
            if (previous != null) {
                float diff = hp - previous;
                if (diff < -0.25f || (showHeals.get() && diff > 0.4f)) {
                    if (popups.size() >= MAX_POPUPS) popups.removeFirst();
                    double angle = random.nextDouble() * Math.PI * 2;
                    double drift = 0.20 + random.nextDouble() * 0.24;
                    popups.add(new Popup(
                            entity.getX() + (random.nextDouble() - 0.5) * 0.35,
                            entity.getY() + entity.getBbHeight() * 0.78,
                            entity.getZ() + (random.nextDouble() - 0.5) * 0.35,
                            Math.cos(angle) * drift,
                            Math.sin(angle) * drift,
                            diff, diff < 0 && critted.remove(entity.getId()) != null, now));
                }
            }
            nextHealth.put(entity.getId(), hp);
        }
        lastHealth.clear();
        lastHealth.putAll(nextHealth);
    }

    @EventHandler(priority = 90)
    private void onIncomingPacket(IncomingPacketEvent event) {
        if (isEnabled() && event.packet() instanceof ClientboundAnimatePacket packet
                && packet.getAction() == ClientboundAnimatePacket.CRITICAL_HIT) {
            critted.put(packet.getId(), System.nanoTime());
        }
    }

    @EventHandler(priority = 80)
    private void onOverlay(OverlayRenderEvent event) {
        if (!isEnabled() || popups.isEmpty() || StreamProofModule.hideHud()) return;
        var client = event.client();
        if (client.player == null || client.level == null || client.gui.hud.isHidden()) return;

        long now = System.nanoTime();
        double maxAge = Math.max(0.25, duration.seconds());
        var camera = client.gameRenderer.mainCamera();
        var matrix = camera.getViewRotationProjectionMatrix(new Matrix4f());
        float guiScale = HudPlacement.scale(client);
        float viewportW = event.graphics().guiWidth() / guiScale;
        float viewportH = event.graphics().guiHeight() / guiScale;
        float userScale = scale.get() / 100f;

        var pose = event.graphics().pose();
        pose.pushMatrix();
        pose.scale(guiScale);
        try (var renderer = new Renderer2D(event.graphics(), TextRenderer.Font.INTER_SEMIBOLD)) {
            Iterator<Popup> it = popups.iterator();
            while (it.hasNext()) {
                Popup p = it.next();
                float t = (float) ((now - p.spawnNanos) * 1.0e-9 / maxAge);
                if (t >= 1f) {
                    it.remove();
                    continue;
                }
                double rise = 1.05 * t - 0.38 * t * t;
                double wx = p.x + p.vx * t - camera.position().x;
                double wy = p.y + rise - camera.position().y;
                double wz = p.z + p.vz * t - camera.position().z;
                Vector4f projected = matrix.transform(new Vector4f((float) wx, (float) wy, (float) wz, 1f));
                if (!projected.isFinite() || projected.w <= 0.001f) continue;
                float sx = (projected.x / projected.w + 1f) * viewportW * 0.5f;
                float sy = (1f - projected.y / projected.w) * viewportH * 0.5f;
                if (sx < -40 || sx > viewportW + 40 || sy < -40 || sy > viewportH + 40) continue;

                boolean heal = p.delta > 0f;
                boolean heavy = p.crit;
                float popBounce = 1f + (float) (Math.exp(-t * 14.0) * Math.sin(t * 26.0 - 0.9) * 0.28);
                float fontSize = BASE_FONT_SIZE * userScale * popBounce * (heavy ? 1.16f : 1f);
                float alpha = t < 0.12f ? FrameClock.smoothStep(t / 0.12f)
                        : 1f - FrameClock.smoothStep((t - 0.12f) / 0.88f);
                if (alpha <= 0.01f) continue;

                String text = heal ? String.format(Locale.ROOT, "+%.1f", p.delta)
                        : heavy ? String.format(Locale.ROOT, "CRIT -%.1f", -p.delta)
                        : String.format(Locale.ROOT, "-%.1f", -p.delta);

                int accent = heal ? 0xFF58F8A2 : (heavy ? SaturnStyle.ring() : SaturnStyle.danger());
                float tw = renderer.text.measure(text, fontSize).width();
                float lh = renderer.text.lineHeight(fontSize);
                float padX = (heavy ? 5f : 3.5f) * userScale;
                float padY = (heavy ? 2.2f : 1.6f) * userScale;
                float boxW = tw + padX * 2f;
                float boxH = lh + padY * 2f;
                float bx = sx - boxW * 0.5f;
                float by = sy - boxH * 0.5f;
                float radius = Math.min(4.5f * userScale, boxH * 0.45f);

                try (var scope = renderer.pushOpacity(alpha)) {
                    renderer.sdf.roundedRect(bx, by, boxW, boxH, radius, SaturnStyle.alpha(0xFF0A0914, 0xCC));
                    renderer.sdf.border(bx, by, boxW, boxH, radius, 0.7f, SaturnStyle.alpha(accent, heavy ? 0xE0 : 0xA8));
                    renderer.text.draw(text, bx + padX, renderer.text.topInBox(by, boxH, fontSize), fontSize, accent, true);
                }
            }
        } finally {
            pose.popMatrix();
        }
    }
}
