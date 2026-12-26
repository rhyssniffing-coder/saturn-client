package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Jump reset: jumps on the damage tick, which makes the hit land while rising so
 * the applied knockback is mostly vertical and much shorter than a grounded or
 * airborne hit. Airborne hits take no extra vertical knockback, so the module
 * only jumps from the ground and then leaves you alone until you land again.
 */
public final class AutoJumpResetModule extends Module {
    private static final double ATTACKER_RANGE = 6.0;
    /** Far enough back that the cooldown has passed, without overflowing the subtraction. */
    private static final int NEVER = -1000;

    private final BooleanSetting onlyWhileLooking = addSetting(new BooleanSetting("Only While Looking At Target", false));
    private final BooleanSetting onlyFromPlayers = addSetting(new BooleanSetting("Only From Players", true));
    private final BooleanSetting cancelInFire = addSetting(new BooleanSetting("Cancel In Fire", false));
    private final PercentSetting chance = addSetting(new PercentSetting("Chance", 100));
    /** Ticks to wait after the hit before jumping; 0 jumps on the damage tick. */
    private final IntSetting delay = addSetting(new IntSetting("Delay (ticks)", 0, 0, 5));
    /** Ticks to wait after a jump before another reset; covers the jump arc so a
     * follow-up hit never lands while airborne (airborne hits slide much farther). */
    private final IntSetting cooldown = addSetting(new IntSetting("Cooldown (ticks)", 10, 0, 40));

    private int ticks;
    private int lastJumpTick = NEVER;
    private int pendingJump;
    private int previousHurtTime;

    public AutoJumpResetModule() {
        super("Auto Jump Reset", "Jumps on the damage tick to soften knockback.", Category.COMBAT);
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
        ticks = 0;
        lastJumpTick = NEVER;
        pendingJump = 0;
        previousHurtTime = 0;
    }

    /** Runs before you move: once the knockback has carried you off the ground it's too late to jump. */
    @EventHandler(priority = 110)
    private void onPreTick(PreTickEvent event) {
        Minecraft client = event.client();
        LocalPlayer player = client.player;
        if (player == null || client.level == null) {
            reset();
            return;
        }
        ticks++;

        if (pendingJump > 0) {
            if (--pendingJump == 0) tryJump(client, player);
            previousHurtTime = player.hurtTime;
            return;
        }

        int hurtTime = player.hurtTime;
        boolean justHit = hurtTime > 0 && previousHurtTime <= 0;
        previousHurtTime = hurtTime;
        if (!justHit) return;

        Player attacker = nearestPlayer(client, player);
        if (onlyFromPlayers.get() && attacker == null) return;
        if (onlyWhileLooking.get() && (attacker == null || !lookingAt(client, player, attacker))) return;
        if (cancelInFire.get() && inFire(client, player)) return;
        if (ThreadLocalRandom.current().nextInt(100) >= chance.get()) return;

        if (delay.get() == 0) tryJump(client, player);
        else pendingJump = delay.get();
    }

    private void tryJump(Minecraft client, LocalPlayer player) {
        if (!player.onGround() || player.isInWater() || player.isInLava() || player.onClimbable()
                || player.isPassenger()) return;
        if (cooldown.get() > 0 && ticks - lastJumpTick < cooldown.get()) return;
        player.jumpFromGround();
        lastJumpTick = ticks;
    }

    private static Player nearestPlayer(Minecraft client, LocalPlayer self) {
        Player closest = null;
        double best = ATTACKER_RANGE * ATTACKER_RANGE;
        for (Player other : client.level.players()) {
            if (other == self || !other.isAlive()) continue;
            double distance = other.distanceToSqr(self);
            if (distance <= best) {
                best = distance;
                closest = other;
            }
        }
        return closest;
    }

    private static boolean lookingAt(Minecraft client, LocalPlayer self, Player target) {
        Vec3 look = self.getViewVector(1.0f).normalize();
        Vec3 delta = target.getEyePosition().subtract(self.getEyePosition());
        if (delta.lengthSqr() < 1.0e-6) return true;
        double dot = look.dot(delta.normalize());
        double fov = Math.max(30.0, client.options.fov().get()) / 2.0;
        return dot >= Math.cos(Math.toRadians(fov));
    }

    private static boolean inFire(Minecraft client, LocalPlayer player) {
        if (player.isInLava()) return true;
        BlockPos feet = player.blockPosition();
        return client.level.getBlockState(feet).getBlock() == Blocks.FIRE
                || client.level.getBlockState(feet).getBlock() == Blocks.SOUL_FIRE
                || client.level.getBlockState(feet.above()).getBlock() == Blocks.FIRE;
    }
}
