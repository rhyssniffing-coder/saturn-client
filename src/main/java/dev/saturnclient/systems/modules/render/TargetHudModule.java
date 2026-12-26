package dev.saturnclient.systems.modules.render;

import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.DigitAnimation;
import dev.saturnclient.renderer.HudPopAnimation;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.SpringAnimation;
import dev.saturnclient.settings.SecondsSetting;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.hud.HudPlacement;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.EntityHitResult;
import org.joml.Matrix3x2f;

import java.util.Locale;

public final class TargetHudModule extends Module implements PlacedHudElement {
    private static final float MIN_WIDTH = 214;
    private static final float HEIGHT = 46;
    private static final float LEAN = HudStyle.lean(HEIGHT);
    private static final float HEAD_WIDTH = 46;
    private static final float NAME_HEIGHT = 27;
    private static final float BAR_HEIGHT = 13;
    private static final int BAR_BLOCKS = 10;
    private static final float RADIUS = HudStyle.RADIUS;
    private static final float FONT_SIZE = 15;
    private static final float HEALTH_SIZE = 25;
    private static final float SMALL_SIZE = 9.5f;
    private static final float DAMAGE_DURATION = 0.35f;
    private static final float TRAIL_HOLD = 0.3f;
    private final SecondsSetting holdTime = addSetting(new SecondsSetting("Hold time", 10, 50));
    private AbstractClientPlayer heldTarget;
    private long lastSeen;
    private final HudPlacement placement = new HudPlacement(0.5f, -1, true, 40);
    private final SpringAnimation visibilityMotion = new SpringAnimation();
    private final SpringAnimation healthMotion = new SpringAnimation();
    private final DigitAnimation healthDigits = new DigitAnimation(HEALTH_SIZE);
    private final SpringAnimation damageTrailMotion = new SpringAnimation();
    private AbstractClientPlayer healthTarget;
    private float previousHealth;
    private int previousHurtTime;
    private float damageAge = DAMAGE_DURATION;
    private float trailHold;
    private boolean trailReleasing;
    private final FrameClock visibilityClock = new FrameClock();
    private float visibility;
    private float width;
    private boolean visible;
    private AbstractClientPlayer exitingTarget;

    public TargetHudModule() {
        super("Target HUD", "Shows your current target's health and status on the HUD.", Category.RENDER);
    }

    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (client.player == null || client.level == null || client.gui.hud.isHidden()) {
            resetHeldTarget();
            clearVisibility();
            return;
        }
        boolean chat = HudPlacement.canDrag(client);
        AbstractClientPlayer selected = isEnabled() ? getTarget(client, chat) : null;
        float delta = visibilityClock.nextDelta();
        visibility = Math.clamp(visibilityMotion.update(selected == null ? 0 : 1, 20, 0.85f,
                delta), 0, 1);
        if (selected != null) exitingTarget = selected;
        AbstractClientPlayer player = exitingTarget;
        if (player == null || player.level() != client.level || selected == null && visibility <= 0.001f) {
            clearVisibility();
            return;
        }
        visible = selected != null;
        if (!chat || !visible) stopDragging();
        float actualHealth = healthFraction(player);
        float totalHealth = player.getHealth() + player.getAbsorptionAmount();
        if (healthTarget != player) {
            healthTarget = player;
            healthMotion.reset(actualHealth);
            damageTrailMotion.reset(actualHealth);
            damageAge = DAMAGE_DURATION;
            trailHold = 0;
            trailReleasing = false;
        } else {
            damageAge = Math.min(DAMAGE_DURATION, damageAge + delta);
            trailHold = Math.max(0, trailHold - delta);
            if (totalHealth < previousHealth - 0.001f || player.hurtTime > previousHurtTime) {
                damageAge = 0;
                if (!trailReleasing && trailHold <= 0) {
                    trailHold = TRAIL_HOLD;
                    damageTrailMotion.reset(damageTrailMotion.value());
                }
            }
        }
        previousHealth = totalHealth;
        previousHurtTime = player.hurtTime;
        float health = Math.clamp(healthMotion.update(actualHealth, 14, 1, delta), 0, 1);
        float trail = trailHold > 0 ? damageTrailMotion.value() : damageTrailMotion.update(actualHealth, 5, 1, delta);
        if (damageTrailMotion.value() < health) damageTrailMotion.reset(health);
        trailReleasing = trailHold <= 0 && damageTrailMotion.value() > health + 0.002f;
        float trailingHealth = Math.max(health, Math.clamp(trail, 0, 1));
        float scale = placement.renderScale(client);
        graphics.pose().pushMatrix();
        graphics.pose().scale(scale);
        try (var renderer = new Renderer2D(graphics, TextRenderer.Font.HITMARKER)) {
            String name = HudStyle.caps(player.getName().getString());
            float targetWidth = Math.max(MIN_WIDTH, HudStyle.heavy(renderer, name).measure(name, FONT_SIZE).width() + HEAD_WIDTH + LEAN * 2 + 88);
            width = width <= 0 ? targetWidth : FrameClock.approach(width, targetWidth, 22, delta);
            if (Math.abs(width - targetWidth) < 0.1f) width = targetWidth;
            placement.update(client, width, HEIGHT);
            renderer.opacity(visibility);
            int edges = placement.touchedEdges();
            HudPopAnimation.pop(graphics.pose(), visibility, placement.x(), placement.y(), width, HEIGHT, edges);
            graphics.pose().translate(placement.x(), placement.y());
            drawHud(renderer, player, width, health, trailingHealth, damageAge, edges, healthDigits, delta);
        } finally {
            graphics.pose().popMatrix();
        }
    }

    private void clearVisibility() {
        visibility = 0;
        visibilityMotion.reset(0);
        visibilityClock.reset();
        exitingTarget = null;
        healthTarget = null;
        healthMotion.reset(0);
        damageTrailMotion.reset(0);
        previousHealth = 0;
        previousHurtTime = 0;
        damageAge = DAMAGE_DURATION;
        trailHold = 0;
        trailReleasing = false;
        width = 0;
        placement.clearSize();
        visible = false;
        stopDragging();
    }

    private AbstractClientPlayer getTarget(Minecraft client, boolean chat) {
        if (chat) {
            resetHeldTarget();
            return client.player;
        }
        AbstractClientPlayer selected = null;
        if (SaturnClient.TARGETS.current() instanceof AbstractClientPlayer reported && reported != client.player
                && reported.isAlive() && !reported.isSpectator() && !Targets.bot(reported)) {
            selected = reported;
        } else if (client.hitResult instanceof EntityHitResult hit
                && hit.getEntity() instanceof AbstractClientPlayer player && player != client.player
                && player.isAlive() && !player.isSpectator() && !Targets.bot(player)) {
            selected = player;
        }
        return holdTarget(selected, holdTime.seconds(), System.nanoTime());
    }

    private static float healthFraction(AbstractClientPlayer player) {
        return Math.clamp(player.getHealth() / Math.max(1, player.getMaxHealth()), 0, 1);
    }

    private void drawHud(Renderer2D renderer, AbstractClientPlayer player, float width, float health,
                         float trailingHealth, float damageAge, int edges, DigitAnimation healthDigits, float delta) {
        String name = HudStyle.caps(player.getName().getString());
        float hurt = 1 - FrameClock.smoothStep(Math.clamp(damageAge / DAMAGE_DURATION, 0, 1));
        float shake = 1 - Math.clamp(damageAge / 0.24f, 0, 1);
        float offset = (float) Math.sin(damageAge * 75) * 2 * shake * shake;
        int life = health > 0.5f ? SaturnStyle.accent()
                : health > 0.25f ? ARGB.srgbLerp((0.5f - health) * 4, SaturnStyle.accent(), SaturnStyle.caution())
                : ARGB.srgbLerp((0.25f - health) * 4, SaturnStyle.caution(), SaturnStyle.danger());
        float absorption = Math.max(0f, player.getAbsorptionAmount());
        // Everything leans the same way: the face, the name plate above and the row of health blocks below.
        float right = width;
        float plateX = HEAD_WIDTH + 2 + HudStyle.lean(HEIGHT - NAME_HEIGHT);
        HudStyle.solid(renderer, plateX, 0, right - plateX, NAME_HEIGHT, HudStyle.dark());
        float barY = NAME_HEIGHT + 3;
        float barX = HEAD_WIDTH + 2 + HudStyle.lean(HEIGHT - barY - BAR_HEIGHT);
        float barWidth = right - HudStyle.lean(barY) - barX;
        HudStyle.solid(renderer, barX, barY, barWidth, HEIGHT - barY, HudStyle.dark());
        float blockX = barX + 3;
        float blockWidth = barWidth - 6;
        float blockY = barY + 2.5f;
        float blockHeight = HEIGHT - barY - 5;
        HudStyle.segments(renderer, blockX, blockY, blockWidth, blockHeight, BAR_BLOCKS, 2, 1, 0x1EFFFFFF);
        HudStyle.segments(renderer, blockX, blockY, blockWidth, blockHeight, BAR_BLOCKS, 2, trailingHealth, SaturnStyle.danger());
        HudStyle.segments(renderer, blockX, blockY, blockWidth, blockHeight, BAR_BLOCKS, 2, health,
                ARGB.srgbLerp(hurt * 0.7f, HudStyle.readable(life), 0xFFFFFFFF));
        if (absorption > 0.05f) {
            HudStyle.segments(renderer, blockX, blockY, blockWidth, 2.5f, BAR_BLOCKS, 2,
                    Math.clamp(absorption / Math.max(1f, player.getMaxHealth()), 0f, 1f), 0xFFFFD84D);
        }
        drawFace(renderer, player, offset, ARGB.srgbLerp(hurt, 0xFFFFFFFF, SaturnStyle.danger()), life);
        float shown = Math.round((health * player.getMaxHealth() + absorption) * 10) / 10f;
        String healthText = shown == Math.round(shown) ? Integer.toString(Math.round(shown)) : String.format(Locale.ROOT, "%.1f", shown);
        healthDigits.update(renderer, healthText, delta);
        int healthColor = ARGB.srgbLerp(hurt, absorption > 0.05f ? 0xFFFFD84D : HudStyle.readable(life), 0xFFFFFFFF);
        float numberRight = right - HudStyle.lean(NAME_HEIGHT) - 5;
        healthDigits.drawRight(renderer, numberRight, renderer.text.topInBox(0, NAME_HEIGHT, HEALTH_SIZE), (glyphX, glyphY) -> healthColor);
        float nameX = plateX + HudStyle.lean(NAME_HEIGHT) + 4;
        float nameRight = numberRight - healthDigits.width() - 6;
        var self = Minecraft.getInstance().player;
        String distance = self == null || self == player ? "" : String.format(Locale.ROOT, "%.1f M AWAY", self.distanceTo(player));
        var heavy = HudStyle.heavy(renderer, name);
        try (var clip = renderer.clips.push(nameX, 0, Math.max(1, nameRight - nameX), NAME_HEIGHT)) {
            heavy.draw(name, nameX, heavy.topInBox(0, distance.isEmpty() ? NAME_HEIGHT : 18, FONT_SIZE), FONT_SIZE, SaturnStyle.text());
            if (!distance.isEmpty()) {
                renderer.text.withFont(TextRenderer.Font.INTER_SEMIBOLD).draw(distance, nameX - 1.5f,
                        renderer.text.withFont(TextRenderer.Font.INTER_SEMIBOLD).topInBox(16, 9, SMALL_SIZE), SMALL_SIZE, SaturnStyle.muted());
            }
        }
    }

    /** The target's face, sheared to match the slabs, in a frame of its health colour. */
    private static void drawFace(Renderer2D renderer, AbstractClientPlayer player, float offset, int tint, int frame) {
        HudStyle.solid(renderer, 0, 0, HEAD_WIDTH + LEAN, HEIGHT, frame);
        var skin = player.getSkin().body().texturePath();
        var pose = renderer.graphics().pose();
        pose.pushMatrix();
        try {
            pose.mul(new Matrix3x2f(1, 0, -HudStyle.LEAN, 1, LEAN, 0));
            float inset = 2.5f;
            float faceWidth = HEAD_WIDTH - inset * 2;
            float faceHeight = HEIGHT - inset * 2;
            renderer.textures.roundedRegion(skin, inset + offset * 0.4f, inset, faceWidth, faceHeight, 0,
                    8f / 64, 8f / 64, 16f / 64, 16f / 64, tint);
            renderer.textures.roundedRegion(skin, inset + offset * 0.4f, inset, faceWidth, faceHeight, 0,
                    40f / 64, 8f / 64, 48f / 64, 16f / 64, tint);
        } finally {
            pose.popMatrix();
        }
    }

    @Override
    public float cornerRadius() {
        return RADIUS;
    }

    @Override
    public HudPlacement placement() {
        return placement;
    }

    @Override
    public boolean visibleForDragging() {
        return visible;
    }

    @Override
    protected void onEnable() {
        healthDigits.reset();
        clearVisibility();
        resetHeldTarget();
    }

    @Override
    protected void onDisable() {
        resetHeldTarget();
        stopDragging();
    }
    private AbstractClientPlayer holdTarget(AbstractClientPlayer selected, double seconds, long now) {
        if (selected != null) {
            heldTarget = selected;
            lastSeen = now;
        }
        if (heldTarget == null || !heldTarget.isAlive() || heldTarget.isSpectator() || heldTarget.isRemoved()
                || now - lastSeen > seconds * 1_000_000_000L) {
            heldTarget = null;
        }
        return heldTarget;
    }

    private void resetHeldTarget() {
        heldTarget = null;
        lastSeen = 0;
    }
}
