package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PostAttackEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.combat.TargetFinder;
import dev.saturnclient.utils.rotation.MoveFix;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.EntityHitResult;

/**
 * Extra melee knockback (sprint knockback and the Knockback enchantment) is applied by
 * the server using the attacker's server-side yaw when the attack is handled, not the
 * direction of the attack packet itself.
 *
 * The server-side yaw is walked to the chosen direction a bounded step per tick using
 * the same silent rotations as the triggerbot's 360-on-hit spin: a RotationManager
 * request plus the rotation packet vanilla streams while turning. No single packet ever
 * snaps the rotation, and the camera never moves. After the hit lands the yaw is walked
 * back to the real view the same way.
 */
public final class KnockbackDisplacementModule extends Module {
    /** Same request slot the triggerbot's 360 spin uses. */
    private static final int PRIORITY = 4;
    /** Give up and turn back if no hit lands while the displaced yaw is held. */
    private static final int MAX_HOLD_TICKS = 15;

    private final ModeSetting direction = addSetting(new ModeSetting("Direction", "Back",
            "Back", "Left", "Right", "Custom").retired("Forward", "Back"));
    private final IntSetting customAngle = addSetting(new IntSetting("Custom angle", 0, -180, 180));
    private final IntSetting turnSpeed = addSetting(new IntSetting("Turn speed", 60, 20, 180));
    private final BooleanSetting powerHitsOnly = addSetting(new BooleanSetting("Sprint / KB hits only", false));

    private enum Phase { IDLE, TURN_OUT, ARMED, TURN_BACK }

    private Phase phase = Phase.IDLE;
    /** Server-side yaw while displaced; it steps by at most one tick's turn per packet. */
    private float displacedYaw;
    private float targetYaw;
    private int holdTicks;

    public KnockbackDisplacementModule() {
        super("Knockback Displacement", "Turns you toward a chosen direction just before a hit so the knockback goes that way, then turns back.", Category.COMBAT);
        customAngle.visibleWhen(() -> direction.get().equals("Custom"));
    }

    @Override
    public void tick(Minecraft client) {
        var player = client.player;
        if (player == null || client.level == null || client.getConnection() == null) {
            phase = Phase.IDLE;
            return;
        }
        float step = Math.max(5f, turnSpeed.get());
        switch (phase) {
            case IDLE -> {
                if (shouldArm(client, player)) beginTurn(client, player);
            }
            case TURN_OUT -> {
                if (stepYaw(client, player, targetYaw, step)) {
                    phase = Phase.ARMED;
                    holdTicks = 0;
                }
            }
            case ARMED -> {
                // Keep the displaced yaw active so movement packets sent this tick carry it.
                SaturnClient.ROTATIONS.requestSilent(new Rotation(displacedYaw, player.getXRot()),
                        step * 2, PRIORITY, MoveFix.OFF);
                if (++holdTicks >= MAX_HOLD_TICKS) startTurnBack(player);
            }
            case TURN_BACK -> {
                if (stepYaw(client, player, player.getYRot(), step)) phase = Phase.IDLE;
            }
        }
    }

    /** Runs right after the attack packet: walk the server yaw back to the real view. */
    @EventHandler(priority = 100)
    private void onPostAttack(PostAttackEvent event) {
        var player = event.client().player;
        if (player != null && (phase == Phase.TURN_OUT || phase == Phase.ARMED)) {
            startTurnBack(player);
        }
    }

    /** Start turning when a melee hit is imminent: target in reach and cooldown ready. */
    private boolean shouldArm(Minecraft client, Player player) {
        float offset = angleOffset();
        if (offset == 0f && !direction.get().equals("Custom")) return false;
        if (powerHitsOnly.get() && !isPowerHit(player)) return false;
        if (player.isUsingItem() || player.getAttackStrengthScale(0) < 0.9f) return false;
        return client.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof Player target
                && TargetFinder.eligible(client, target, true) && AttackUtils.isInRange(player, hit);
    }

    private void beginTurn(Minecraft client, Player player) {
        Rotation server = SaturnClient.ROTATIONS.serverRotation();
        displacedYaw = server != null ? server.yaw() : player.getYRot();
        targetYaw = displacedYaw + angleOffset();
        phase = Phase.TURN_OUT;
        holdTicks = 0;
    }

    private void startTurnBack(Player player) {
        targetYaw = player.getYRot();
        phase = Phase.TURN_BACK;
    }

    /**
     * Moves the silent server yaw one bounded step toward {@code to}; true once arrived.
     * Mirrors the triggerbot's 360 spin: a RotationManager request for the stepped yaw
     * plus the rotation packet vanilla would stream while turning that much.
     */
    private boolean stepYaw(Minecraft client, Player player, float to, float step) {
        float diff = RotationUtils.wrapDegrees(to - displacedYaw);
        if (Math.abs(diff) <= step) {
            displacedYaw = to;
        } else {
            displacedYaw += Math.signum(diff) * step;
        }
        SaturnClient.ROTATIONS.requestSilent(new Rotation(displacedYaw, player.getXRot()),
                step * 2, PRIORITY, MoveFix.OFF);
        // Vanilla only emits rotation packets while your real view moves, so a silent
        // turn would otherwise never reach the server while standing still.
        client.getConnection().send(new ServerboundMovePlayerPacket.Rot(displacedYaw, player.getXRot(),
                player.onGround(), player.horizontalCollision));
        return Math.abs(RotationUtils.wrapDegrees(to - displacedYaw)) < 0.01f;
    }

    private float angleOffset() {
        return switch (direction.get()) {
            case "Back" -> 180f;
            case "Left" -> -90f;
            case "Right" -> 90f;
            case "Custom" -> RotationUtils.wrapDegrees(customAngle.get());
            default -> 0f;
        };
    }

    private static boolean isPowerHit(Player player) {
        if (player.isSprinting()) return true;
        var stack = player.getMainHandItem();
        if (stack.isEmpty()) return false;
        // Knockback is an enchantment effect, not an attribute modifier, so ask for its level.
        return player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.KNOCKBACK)
                .map(holder -> EnchantmentHelper.getItemEnchantmentLevel(holder, stack) > 0).orElse(false);
    }

    @Override
    protected void onDisable() {
        phase = Phase.IDLE;
        holdTicks = 0;
    }
}
