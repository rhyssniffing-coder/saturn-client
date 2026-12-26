package dev.saturnclient.systems.modules.render;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.TargetFinder;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.KineticWeapon;
import net.minecraft.world.phys.Vec3;

/**
 * While charging a kinetic spear, shows the damage the charge would actually deal.
 * Mirrors vanilla's {@link KineticWeapon#damageEntities} maths: base attack damage
 * plus {@code floor(max(0, selfSpeed - targetSpeed) * damageMultiplier)} along the
 * look axis, and only when the weapon's own damage conditions pass.
 */
public final class SpearChargeDamageModule extends Module {
    private final BooleanSetting bar = addSetting(new BooleanSetting("Bar", true));
    private final BooleanSetting lineOfSight = addSetting(new BooleanSetting("Line of sight", true));
    private final IntSetting yOffset = addSetting(new IntSetting("Y offset", 30, -80, 200));
    private final IntSetting xOffset = addSetting(new IntSetting("X offset", 0, -200, 200));
    private float shown;
    private float scale;
    private long lastFrame;

    public SpearChargeDamageModule() {
        super("Spear Charge Damage", "Shows how much damage your spear will do while you charge it.", Category.RENDER);
    }

    @EventHandler
    private void onOverlay(OverlayRenderEvent event) {
        var client = event.client();
        var player = client.player;
        if (player == null || !isEnabled()) {
            hidden();
            return;
        }
        ItemStack held = player.getMainHandItem();
        var kinetic = held == null ? null : held.get(DataComponents.KINETIC_WEAPON);
        boolean charging = kinetic != null && player.isUsingItem()
                && player.getUsedItemHand() == net.minecraft.world.InteractionHand.MAIN_HAND;

        Vec3 eyes = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0f);
        Player target = charging ? TargetFinder.nearest(client, !lineOfSight.get(),
                t -> TargetFinder.hitboxDistanceSqr(eyes, t) <= 49.0 && inCone(eyes, look, t),
                player::distanceToSqr) : null;

        long now = System.currentTimeMillis();
        float step = lastFrame == 0 ? 0 : (now - lastFrame) / 500.0f;
        float seconds = Math.min(step / 2, 0.1f);
        lastFrame = now;
        scale += (target != null ? step : -step);
        scale = Math.clamp(scale, 0f, 1f);
        if (scale <= 0.01f) {
            shown = 0;
            return;
        }
        float eased = backInOut(scale);

        float damage = 0;
        boolean lethal = false;
        if (target != null) {
            int used = held.getUseDuration(player) - player.getUseItemRemainingTicks();
            double selfSpeed = look.dot(KineticWeapon.getMotion(player));
            double targetSpeed = look.dot(KineticWeapon.getMotion(target));
            double relative = Math.max(0, selfSpeed - targetSpeed);
            boolean allowed = used >= kinetic.delayTicks()
                    && kinetic.damageConditions().map(c -> c.test(used, selfSpeed, relative, 1.0)).orElse(true);
            if (allowed) {
                double base = player.getAttributeValue(Attributes.ATTACK_DAMAGE);
                damage = (float) (base + Math.floor(relative * kinetic.damageMultiplier()));
                lethal = damage >= target.getHealth() + target.getAbsorptionAmount();
            }
            shown += (damage - shown) * (1 - (float) Math.exp(-30 * seconds));
        } else {
            shown -= shown * (1 - (float) Math.exp(-13 * seconds));
        }
        if (shown < 0.05f) {
            shown = 0;
        }

        try (Renderer2D r = new Renderer2D(event.graphics(), TextRenderer.Font.INTER)) {
            var window = client.getWindow();
            float width = 88, height = bar.get() ? 24 : 18;
            float cx = window.getGuiScaledWidth() / 2f + xOffset.get();
            float cy = window.getGuiScaledHeight() / 2f + yOffset.get();
            float x = cx - width / 2f, y = cy - height / 2f;
            r.sdf.roundedRect(cx - width * eased / 2f, cy - height * eased / 2f,
                    width * eased, height * eased, 4, 0x96101014);
            if (eased < 0.6f) {
                return;
            }
            String label = lethal ? "LETHAL" : "Damage: " + Math.round(shown) + " HP";
            if (bar.get()) {
                float progress = Math.clamp(shown / 20f, 0f, 1f);
                float barX = x + 7, barY = y + height - 7, barW = width - 14;
                r.sdf.rect(barX, barY, barW, 4, 0x5A000000);
                if (barW * progress > 0) {
                    int color = (220 << 24) | ((int) ((1 - progress) * 255) << 16) | ((int) (progress * 255) << 8);
                    r.sdf.rect(barX, barY, barW * progress, 4, color);
                }
            }
            float textWidth = r.text.measure(label, 7).width();
            int textColor = lethal ? 0xFFFF5555 : 0xFFFFFFFF;
            r.text.draw(label, x + (width - textWidth) / 2f, y + (bar.get() ? 3 : 5), 7, textColor, true);
        }
    }

    private void hidden() {
        scale = 0;
        shown = 0;
        lastFrame = 0;
    }

    private static boolean inCone(Vec3 eyes, Vec3 look, Player target) {
        Vec3 to = chestPoint(target).subtract(eyes);
        double length = to.length();
        return length < 1.0e-4 || look.dot(to.scale(1.0 / length)) > 0.88;
    }

    private static Vec3 chestPoint(Player target) {
        return new Vec3(target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ());
    }

    private static float backInOut(float t) {
        float c1 = 1.70158f, c2 = c1 * 1.525f;
        return t < 0.5f
                ? (float) (Math.pow(2 * t, 2) * ((c2 + 1) * 2 * t - c2)) / 2
                : (float) (Math.pow(2 * t - 2, 2) * ((c2 + 1) * (t * 2 - 2) + c2) + 2) / 2;
    }
}
