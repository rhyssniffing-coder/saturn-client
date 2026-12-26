package dev.saturnclient.systems.modules.render;

import java.util.HashSet;
import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.renderer.DistanceScale;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.settings.SecondsSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.utils.hud.HudPlacement;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Standalone world-space health indicators inspired by Health Indicators by AdyTech99.
 * This module does not depend on AutoTrap and uses Saturn Client's own renderer/settings.
 */
public final class HealthIndicatorsModule extends Module {
    private static final float BAR_WIDTH = 68;
    private static final float BAR_HEIGHT = 7;
    private static final float BAR_RADIUS = 3;
    private static final float NUMBER_SIZE = 12;
    private static final int HEART_WIDTH = 7;
    private static final int HEART_HEIGHT = 6;
    private static final String[] HEART_PIXELS = {
            ".##.##.",
            "#######",
            "#######",
            ".#####.",
            "..###..",
            "...#..."
    };

    private final ModeSetting display = addSetting(new ModeSetting("Display", "Bar", "Bar", "Number", "Both", "Hearts"));
    private final BooleanSetting players = addSetting(new BooleanSetting("Players", true));
    private final BooleanSetting passive = addSetting(new BooleanSetting("Passive mobs", true));
    private final BooleanSetting hostile = addSetting(new BooleanSetting("Hostile mobs", true));
    private final BooleanSetting others = addSetting(new BooleanSetting("Other living", true));
    private final BooleanSetting self = addSetting(new BooleanSetting("Self", false));
    private final BooleanSetting throughWalls = addSetting(new BooleanSetting("Through walls", false));
    private final BooleanSetting overridePlayers = addSetting(new BooleanSetting("Override players", false));
    private final BooleanSetting damagedOnly = addSetting(new BooleanSetting("Damaged only", false));
    private final PercentSetting maxHealthPercent = addSetting(new PercentSetting("Damaged below", 100));
    private final BooleanSetting afterAttack = addSetting(new BooleanSetting("After attack", false));
    private final SecondsSetting attackTime = addSetting(new SecondsSetting("Attack time", 30, 200));
    private final BooleanSetting lookingAt = addSetting(new BooleanSetting("Looking at", false));
    private final IntSetting reach = addSetting(new IntSetting("Look reach", 4, 1, 16));
    private final BooleanSetting withinDistance = addSetting(new BooleanSetting("Within distance", false));
    private final IntSetting distance = addSetting(new IntSetting("Distance", 64, 4, 256));
    private final PercentSetting size = addSetting(new PercentSetting("Size", 100));
    private final IntSetting offset = addSetting(new IntSetting("Offset", 10, 0, 48));
    private final IntSetting heartSize = addSetting(new IntSetting("Heart size", 1, 1, 4));
    private final IntSetting heartSpacing = addSetting(new IntSetting("Heart spacing", 1, 0, 6));
    private final IntSetting maxHearts = addSetting(new IntSetting("Max hearts", 10, 1, 20));
    private final BooleanSetting absorptionHearts = addSetting(new BooleanSetting("Absorption hearts", true));
    private final IntSetting decimals = addSetting(new IntSetting("Decimals", 1, 0, 2));
    private final BooleanSetting statusColors = addSetting(new BooleanSetting("Status colors", true));
    private final BooleanSetting hardcore = addSetting(new BooleanSetting("Hardcore style", false));
    private final BooleanSetting damageTrail = addSetting(new BooleanSetting("Damage trail", true));
    private final BooleanSetting attackDirection = addSetting(new BooleanSetting("Attack direction", false));
    private final SecondsSetting directionTime = addSetting(new SecondsSetting("Direction time", 40, 100));

    private final Map<UUID, Integer> attacked = new HashMap<>();
    private final Map<UUID, Trail> trails = new HashMap<>();
    private final FrameClock clock = new FrameClock();
    private float lastHurtTime;
    private float directionAge = Float.MAX_VALUE;
    private float directionAngle;

    private static final class Trail {
        float value;
        float previous;
        float hold;

        Trail(float health) {
            value = previous = health;
        }
    }

    public HealthIndicatorsModule() {
        super("Health Indicators", "Shows floating health bars, hearts and numbers above entities.", Category.RENDER);
        maxHealthPercent.visibleWhen(damagedOnly::get);
        attackTime.visibleWhen(afterAttack::get);
        reach.visibleWhen(lookingAt::get);
        distance.visibleWhen(withinDistance::get);
        decimals.visibleWhen(() -> display.get().equals("Number") || display.get().equals("Both"));
        hardcore.visibleWhen(() -> !heartsMode());
        statusColors.visibleWhen(() -> !heartsMode());
        damageTrail.visibleWhen(() -> !heartsMode());
        heartSize.visibleWhen(this::heartsMode);
        heartSpacing.visibleWhen(this::heartsMode);
        maxHearts.visibleWhen(this::heartsMode);
        absorptionHearts.visibleWhen(this::heartsMode);
        directionTime.visibleWhen(attackDirection::get);
    }

    private boolean heartsMode() {
        return display.get().equals("Hearts");
    }

    @Override
    protected void onEnable() {
        reset();
    }

    @Override
    protected void onDisable() {
        reset();
    }

    private void reset() {
        attacked.clear();
        trails.clear();
        clock.reset();
        lastHurtTime = 0;
        directionAge = Float.MAX_VALUE;
        directionAngle = 0;
    }

    @Override
    public void tick(Minecraft client) {
        attacked.values().removeIf(ticks -> --ticks <= 0);
        var player = client.player;
        if (player == null) {
            return;
        }
        if (attackDirection.get() && player.hurtTime > lastHurtTime && player.getHurtDir() != 0) {
            directionAge = 0;
            // The angle points from +X; turn it so a hit from the front is drawn at the top.
            directionAngle = player.getHurtDir() + 180;
        }
        lastHurtTime = player.hurtTime;
        directionAge += 0.05f;
    }

    @EventHandler
    private void onAttack(AttackEvent event) {
        if (!isEnabled() || !afterAttack.get() || event.client().level == null) return;
        var entity = event.client().level.getEntity(event.entityId());
        if (entity instanceof LivingEntity living) {
            attacked.put(living.getUUID(), (int) Math.max(1, Math.round(attackTime.seconds() * 20)));
        }
    }

    @EventHandler(priority = 30)
    private void onOverlayRender(OverlayRenderEvent event) {
        render(event.client(), event.graphics());
    }

    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!isEnabled() || client.player == null || client.level == null || client.gui.hud.isHidden()) return;
        float delta = clock.nextDelta();
        var camera = client.gameRenderer.mainCamera();
        var matrix = camera.getViewRotationProjectionMatrix(new Matrix4f());
        float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        float scale = HudPlacement.scale(client);
        float viewportWidth = graphics.guiWidth() / scale;
        float viewportHeight = graphics.guiHeight() / scale;

        var entities = new ArrayList<LivingEntity>();
        for (var entity : client.level.entitiesForRendering()) {
            if (entity instanceof LivingEntity living && shown(client, living)) entities.add(living);
        }
        if (trails.size() > entities.size() + 32) {
            var present = new HashSet<UUID>();
            for (var entity : entities) present.add(entity.getUUID());
            trails.keySet().retainAll(present);
        }
        entities.sort(Comparator.comparingDouble((LivingEntity entity) -> entity.distanceToSqr(client.player)).reversed());

        graphics.pose().pushMatrix();
        graphics.pose().scale(scale);
        try (var renderer = new Renderer2D(graphics)) {
            for (var entity : entities) {
                var attachment = entity.getAttachments().getNullable(EntityAttachment.NAME_TAG, 0, entity.getYRot(partialTick));
                double lift = attachment == null ? entity.getBbHeight() + 0.5 : attachment.y + 0.5;
                var anchor = entity.getPosition(partialTick).add(0, lift, 0).subtract(camera.position());
                var projected = matrix.transform(new Vector4f((float) anchor.x, (float) anchor.y, (float) anchor.z, 1));
                if (!projected.isFinite() || projected.w <= 0.001f) continue;
                float centerX = (projected.x / projected.w + 1) * viewportWidth / 2;
                float centerY = (1 - projected.y / projected.w) * viewportHeight / 2 - offset.get();
                float indicatorScale = DistanceScale.atDepth(DistanceScale.depth(projected.w, matrix), 1.25f)
                        * size.get() / 100f;
                float margin = heartsMode() ? heartRowWidth() * indicatorScale : BAR_WIDTH;
                if (centerX < -margin || centerX > viewportWidth + margin
                        || centerY < -32 || centerY > viewportHeight + 32) continue;
                drawIndicator(renderer, entity, centerX, centerY, indicatorScale, delta);
            }
            if (attackDirection.get()) drawDamageDirection(renderer, viewportWidth / 2, viewportHeight / 2);
        } finally {
            graphics.pose().popMatrix();
        }
    }

    private boolean shown(Minecraft client, LivingEntity entity) {
        var player = client.player;
        if (entity.isRemoved() || !entity.isAlive() || entity.isSpectator() || entity.isInvisibleTo(player)) return false;
        if (entity == player) return self.get();
        if (entity instanceof Player target) {
            if (!players.get() || Targets.bot(target)) return false;
        } else if (entity instanceof AgeableMob) {
            if (!passive.get()) return false;
        } else if (entity instanceof Monster) {
            if (!hostile.get()) return false;
        } else if (!others.get()) {
            return false;
        }
        if (!throughWalls.get() && !player.hasLineOfSight(entity)) return false;

        boolean override = overridePlayers.get() && entity instanceof Player;
        if (override) return true;
        if (damagedOnly.get()) {
            float fraction = healthFraction(entity);
            if ((fraction >= 1 || fraction > maxHealthPercent.get() / 100f) && entity.getAbsorptionAmount() <= 0) return false;
        }
        if (afterAttack.get() && !attacked.containsKey(entity.getUUID())) return false;
        if (lookingAt.get() && !lookingAt(client, entity)) return false;
        if (withinDistance.get() && entity.distanceTo(player) > distance.get()) return false;
        return true;
    }

    private boolean lookingAt(Minecraft client, LivingEntity entity) {
        var camera = client.getCameraEntity();
        if (camera == null || client.level == null) return false;
        double reach = this.reach.get();
        Vec3 eyes = camera.getEyePosition(0);
        Vec3 direction = camera.getViewVector(0);
        Vec3 end = eyes.add(direction.scale(reach));
        AABB search = camera.getBoundingBox().expandTowards(direction.scale(reach)).inflate(1);
        var hit = ProjectileUtil.getEntityHitResult(client.level, camera, eyes, end, search,
                candidate -> !candidate.isSpectator() && candidate.isPickable() && candidate != camera, (float) reach);
        return hit instanceof EntityHitResult result && result.getEntity() == entity;
    }

    private void drawIndicator(Renderer2D renderer, LivingEntity entity, float centerX, float centerY,
                               float scale, float delta) {
        float health = Math.clamp(healthFraction(entity), 0, 1);
        float absorption = Math.clamp(entity.getAbsorptionAmount() / Math.max(1, entity.getMaxHealth()), 0, 1);
        String mode = display.get();
        boolean hearts = mode.equals("Hearts");
        boolean bar = !hearts && (mode.equals("Bar") || mode.equals("Both"));
        boolean number = !hearts && (mode.equals("Number") || mode.equals("Both"));
        float textHeight = renderer.text.lineHeight(NUMBER_SIZE);
        float width = hearts ? heartRowWidth() : BAR_WIDTH;
        float height = hearts ? HEART_HEIGHT * heartSize.get() : BAR_HEIGHT;
        if (number && !bar) {
            width = Math.max(28, renderer.text.measure(healthText(entity), NUMBER_SIZE).width() + 8);
            height = textHeight + 2;
        }
        float left = centerX - width * scale / 2;
        float top = centerY - height * scale;
        var pose = renderer.graphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(centerX, centerY);
            pose.scale(scale);
            left = -width / 2;
            top = -height;
            if (hearts) {
                drawHearts(renderer, left, top, health, absorption);
            } else {
                if (bar && number) {
                    renderer.text.draw(healthText(entity), -renderer.text.measure(healthText(entity), NUMBER_SIZE).width() / 2,
                            top - textHeight - 2, NUMBER_SIZE, textColor(entity), true);
                } else if (number) {
                    renderer.text.draw(healthText(entity), left + 4, top + 1, NUMBER_SIZE, textColor(entity), true);
                }
                if (bar) {
                    float barTop = top;
                    float radius = hardcore.get() ? 0 : BAR_RADIUS;
                    renderer.sdf.shadow(left, barTop, width, BAR_HEIGHT, radius, 5,
                            SaturnStyle.alpha(SaturnStyle.track(), 0x99));
                    renderer.sdf.roundedRect(left, barTop, width, BAR_HEIGHT, radius, SaturnStyle.track());
                    renderer.sdf.border(left, barTop, width, BAR_HEIGHT, radius, 1, SaturnStyle.borderSoft());
                    float innerWidth = width - 2;
                    float filled = innerWidth * health;
                    float trailing = trailingHealth(entity, health, delta) * innerWidth;
                    if (damageTrail.get() && trailing > filled + 0.2f) {
                        renderer.sdf.clippedRoundedRect(left + 1, barTop + 1, innerWidth, BAR_HEIGHT - 2, radius,
                                SaturnStyle.danger(), left + filled, barTop, left + trailing + 1, barTop + BAR_HEIGHT);
                    }
                    if (filled > 0) {
                        renderer.sdf.clippedRoundedRect(left + 1, barTop + 1, innerWidth, BAR_HEIGHT - 2, radius,
                                healthColor(entity, health), left, barTop, left + filled + 1, barTop + BAR_HEIGHT);
                    }
                    if (absorption > 0) {
                        float start = innerWidth * health;
                        float end = Math.min(innerWidth, start + innerWidth * absorption);
                        if (end > start) {
                            renderer.sdf.clippedRoundedRect(left + 1, barTop + 1, innerWidth, BAR_HEIGHT - 2, radius,
                                    SaturnStyle.absorption(), left + start, barTop, left + end, barTop + BAR_HEIGHT);
                        }
                    }
                }
            }
        } finally {
            pose.popMatrix();
        }
    }

    private float heartRowWidth() {
        int count = Math.max(1, maxHearts.get());
        float cell = Math.max(1, heartSize.get());
        return (count * HEART_WIDTH + (count - 1) * heartSpacing.get()) * cell;
    }

    private void drawHearts(Renderer2D renderer, float left, float top, float health, float absorption) {
        int count = Math.max(1, maxHearts.get());
        float cell = Math.max(1, heartSize.get());
        float pitch = cell * (HEART_WIDTH + heartSpacing.get());
        int filledHalves = Math.round(health * count * 2);
        int totalHalves = Math.min(count * 2, filledHalves
                + (absorptionHearts.get() ? Math.round(absorption * count * 2) : 0));
        for (int i = 0; i < count; i++) {
            float x = left + i * pitch;
            int filled = Math.clamp(filledHalves - i * 2, 0, 2);
            drawHeartPixels(renderer, x, top, cell, 0, 2, SaturnStyle.track());
            if (filled > 0) drawHeartPixels(renderer, x, top, cell, 0, filled, SaturnStyle.danger());
            int gold = Math.clamp(totalHalves - i * 2 - filled, 0, 2);
            if (gold > 0) drawHeartPixels(renderer, x, top, cell, filled, filled + gold, SaturnStyle.absorption());
        }
    }

    private void drawHeartPixels(Renderer2D renderer, float x, float y, float cell,
                                 int fromHalf, int toHalf, int color) {
        int split = (HEART_WIDTH + 1) / 2;
        int fromColumn = fromHalf <= 0 ? 0 : split;
        int toColumn = toHalf >= 2 ? HEART_WIDTH : split;
        for (int row = 0; row < HEART_HEIGHT; row++) {
            String pixels = HEART_PIXELS[row];
            int column = fromColumn;
            while (column < toColumn) {
                if (pixels.charAt(column) != '#') {
                    column++;
                    continue;
                }
                int end = column;
                while (end < toColumn && pixels.charAt(end) == '#') end++;
                renderer.fill(x + column * cell, y + row * cell, (end - column) * cell, cell, color);
                column = end;
            }
        }
    }

    private float trailingHealth(LivingEntity entity, float health, float delta) {
        var trail = trails.computeIfAbsent(entity.getUUID(), ignored -> new Trail(health));
        if (health < trail.previous - 0.001f) {
            trail.value = trail.previous;
            trail.hold = 0.35f;
        }
        trail.hold = Math.max(0, trail.hold - delta);
        if (trail.hold <= 0) trail.value = FrameClock.approach(trail.value, health, 9, delta);
        trail.value = Math.max(health, trail.value);
        trail.previous = health;
        return Math.clamp(trail.value, 0, 1);
    }

    private static float healthFraction(LivingEntity entity) {
        return entity.getHealth() / Math.max(1, entity.getMaxHealth());
    }

    private String healthText(LivingEntity entity) {
        float total = entity.getHealth() + entity.getAbsorptionAmount();
        int places = decimals.get();
        return places == 0 ? Integer.toString(Math.round(total))
                : String.format(Locale.ROOT, "%." + places + "f", total);
    }

    private int healthColor(LivingEntity entity, float fraction) {
        if (hardcore.get()) return SaturnStyle.danger();
        if (statusColors.get()) {
            if (entity.hasEffect(MobEffects.WITHER)) return SaturnStyle.panelInset();
            if (entity.hasEffect(MobEffects.POISON)) return SaturnStyle.poison();
            if (entity.isFullyFrozen()) return SaturnStyle.frozen();
        }
        int low = SaturnStyle.danger();
        int middle = SaturnStyle.caution();
        int high = SaturnStyle.good();
        int color = fraction < 0.5f ? ARGB.srgbLerp(fraction * 2, low, middle)
                : ARGB.srgbLerp((fraction - 0.5f) * 2, middle, high);
        if (statusColors.get() && entity.hasEffect(MobEffects.REGENERATION)) {
            float pulse = 0.5f + 0.5f * (float) Math.sin(System.nanoTime() / 110_000_000.0);
            color = ARGB.srgbLerp(pulse * 0.35f, color, SaturnStyle.ring());
        }
        return color;
    }

    private int textColor(LivingEntity entity) {
        if (!statusColors.get()) return SaturnStyle.text();
        if (entity.hasEffect(MobEffects.POISON)) return SaturnStyle.poison();
        if (entity.hasEffect(MobEffects.WITHER)) return SaturnStyle.muted();
        if (entity.isFullyFrozen()) return SaturnStyle.frozen();
        return SaturnStyle.text();
    }

    private void drawDamageDirection(Renderer2D renderer, float centerX, float centerY) {
        float duration = (float) directionTime.seconds();
        if (directionAge >= duration) return;
        int alpha = Math.round(255 * (1 - directionAge / duration));
        int color = SaturnStyle.alpha(SaturnStyle.danger(), alpha);
        float angle = (float) Math.toRadians(directionAngle);
        float radius = 54;
        float tipX = centerX + (float) Math.cos(angle) * radius;
        float tipY = centerY + (float) Math.sin(angle) * radius;
        float baseX = centerX + (float) Math.cos(angle) * (radius - 16);
        float baseY = centerY + (float) Math.sin(angle) * (radius - 16);
        float side = angle + 1.25f;
        float sideX = baseX + (float) Math.cos(side) * 9;
        float sideY = baseY + (float) Math.sin(side) * 9;
        float otherX = baseX + (float) Math.cos(angle - 1.25f) * 9;
        float otherY = baseY + (float) Math.sin(angle - 1.25f) * 9;
        renderer.sdf.roundLine(baseX, baseY, tipX, tipY, 4, color);
        renderer.sdf.roundLine(sideX, sideY, tipX, tipY, 4, color);
        renderer.sdf.roundLine(otherX, otherY, tipX, tipY, 4, color);
    }
}
