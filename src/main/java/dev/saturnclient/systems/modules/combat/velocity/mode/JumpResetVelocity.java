package dev.saturnclient.systems.modules.combat.velocity.mode;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.combat.velocity.VelocityModule;
import dev.saturnclient.utils.player.Gameplay;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.ThreadLocalRandom;

public final class JumpResetVelocity extends VelocityMode {
    private final PercentSetting chance = add(new PercentSetting("Chance", 100));
    private final ModeSetting cooldown = add(new ModeSetting("Jump cooldown", "Ticks", "Off", "Ticks", "Hits"));
    private final IntSetting ticks = add(new IntSetting("Ticks until jump", 2, 0, 20), () -> cooldown.get().equals("Ticks"));
    private final IntSetting hits = add(new IntSetting("Hits until jump", 2, 0, 10), () -> cooldown.get().equals("Hits"));
    private final BooleanSetting onlyFromPlayers = add(new BooleanSetting("Only from players", true));
    private final BooleanSetting onlySprinting = add(new BooleanSetting("Only while sprinting", true));
    private final BooleanSetting onlyLooking = add(new BooleanSetting("Only while looking at them", false));
    private final BooleanSetting skipBurning = add(new BooleanSetting("Not while burning", false));
    private final IntSetting delay = add(new IntSetting("Jump delay", 0, 0, 5));
    private int jumpCounter;
    private int pending;

    public JumpResetVelocity(VelocityModule module) {
        super(module, "Jump Reset");
    }

    @Override
    public void enable() {
        reset();
    }

    @Override
    public void disable() {
        reset();
    }

    private void reset() {
        jumpCounter = 0;
        pending = 0;
    }

    /** Only a hit by someone pushes you: falling, fire, poison and hunger never do. */
    private boolean worthJumping(Minecraft client, LocalPlayer player) {
        var source = player.getLastDamageSource();
        Entity attacker = source == null ? null : source.getEntity();
        if (attacker == null || attacker == player || onlyFromPlayers.get() && !(attacker instanceof Player)) return false;
        if (skipBurning.get() && (player.isOnFire() || player.isInLava())) return false;
        return !onlyLooking.get() || lookingAt(client, player, attacker);
    }

    private static boolean lookingAt(Minecraft client, LocalPlayer player, Entity target) {
        Vec3 delta = target.getEyePosition().subtract(player.getEyePosition());
        if (delta.lengthSqr() < 1.0e-6) return true;
        double half = Math.max(30, client.options.fov().get()) / 2.0;
        return player.getViewVector(1).dot(delta.normalize()) >= Math.cos(Math.toRadians(half));
    }

    @Override
    public Input prepareInput(Minecraft client, Input input) {
        var player = client.player;
        if (pending > 0) return --pending == 0 && player.onGround() ? jump(input) : input;
        boolean cooldownReady = switch (cooldown.get()) {
            case "Ticks" -> jumpCounter >= ticks.get();
            case "Hits" -> jumpCounter >= hits.get();
            default -> true;
        };
        if (!player.isAlive() || player.isSpectator() || !Gameplay.focused(client) || player.hurtTime != 9 || !player.onGround()
                || onlySprinting.get() && !player.isSprinting() || !worthJumping(client, player) || !cooldownReady
                || ThreadLocalRandom.current().nextInt(100) >= chance.get()) {
            if (!cooldown.get().equals("Hits") || player.hurtTime == 9) {
                if (jumpCounter < Integer.MAX_VALUE) {
                    jumpCounter++;
                }
            }
            return input;
        }
        jumpCounter = 0;
        pending = delay.get();
        return pending > 0 ? input : jump(input);
    }

    private static Input jump(Input input) {
        return new Input(input.forward(), input.backward(), input.left(), input.right(),
                true, input.shift(), input.sprint());
    }
}
