package dev.saturnclient.utils.rotation;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.Setting;

import net.minecraft.client.Minecraft;

import java.util.Random;
import java.util.function.Consumer;

public final class RotationSettings {
    private static final float MAX_DEGREES_PER_TICK = 180;
    private static final Random RANDOM = new Random();
    private final IntSetting speed = new IntSetting("Speed", 100, 1, 100).bounded();
    private final ModeSetting rotationMode = new ModeSetting("Rotation", "Linear", "Interpolated", "Linear");
    private final BooleanSetting silent = new BooleanSetting("Silent", true);
    private final BooleanSetting humanize = new BooleanSetting("Humanize", true);
    private final IntSetting jitter = new IntSetting("Aim jitter", 2, 0, 10);
    private final MoveFixSettings correction;

    public RotationSettings(Consumer<Setting<?>> register) {
        register.accept(speed);
        register.accept(rotationMode);
        register.accept(silent);
        register.accept(humanize);
        register.accept(jitter);
        correction = new MoveFixSettings(register, silent::get);
    }

    public boolean silent() {
        return silent.get();
    }

    public BooleanSetting silentSetting() {
        return silent;
    }

    public void setSilent(boolean value) {
        silent.setValue(value);
    }

    public void request(Minecraft client, Rotation target, int priority) {
        request(client, target, priority, correction.get());
    }

    public void requestGlide(Minecraft client, Rotation target, int priority) {
        MoveFix configured = correction.get();
        request(client, target, priority, configured == MoveFix.OFF ? MoveFix.SILENT : configured);
    }

    private void request(Minecraft client, Rotation target, int priority, MoveFix movement) {
        Rotation rotation = humanize.get() ? jittered(client, interpolate(client, target)) : interpolate(client, target);
        if (silent.get()) {
            SaturnClient.ROTATIONS.requestSilent(rotation, degreesPerTick(), priority, movement);
        } else {
            SaturnClient.ROTATIONS.request(rotation, degreesPerTick(), priority);
        }
    }

    /** Random aim offset, occasional overshoot, and per-tick speed variance so paths aren't machine-perfect. */
    private Rotation jittered(Minecraft client, Rotation target) {
        float amount = jitter.get();
        float yaw = target.yaw();
        float pitch = target.pitch();
        if (amount > 0) {
            yaw += (RANDOM.nextFloat() * 2 - 1) * amount;
            pitch += (RANDOM.nextFloat() * 2 - 1) * amount * 0.5f;
            if (RANDOM.nextFloat() < 0.15f) {
                yaw += (RANDOM.nextFloat() * 2 - 1) * amount;
            }
            pitch = Math.clamp(pitch, -90f, 90f);
        }
        Rotation jitteredRotation = new Rotation(yaw, pitch);
        if (silent.get()) {
            var snapped = RotationUtils.snapToSensitivity(jitteredRotation, current(client));
            return snapped != null ? snapped : jitteredRotation;
        }
        return jitteredRotation;
    }

    public void holdLocalRotation(Minecraft client) {
        SaturnClient.ROTATIONS.holdLocalRotation(client, silent.get() ? correction.get() : MoveFix.OFF);
    }

    public Rotation current(Minecraft client) {
        Rotation current = silent.get() ? SaturnClient.ROTATIONS.packetRotation() : null;
        if (current == null && silent.get()) {
            current = SaturnClient.ROTATIONS.serverRotation();
        }
        return current != null ? current : new Rotation(client.player.getYRot(), client.player.getXRot());
    }

    public Rotation interpolate(Minecraft client, Rotation target) {
        if (rotationMode.get().equals("Linear")) {
            return target;
        }
        Rotation current = current(client);
        float yawDelta = RotationUtils.yawDifference(current.yaw(), target.yaw());
        float pitchDelta = target.pitch() - current.pitch();
        float yawStep = rotationStep(yawDelta);
        float pitchStep = rotationStep(pitchDelta);
        if (silent.get()) {
            var snapped = RotationUtils.snapToSensitivity(
                    new Rotation(current.yaw() + yawStep, current.pitch() + pitchStep), current);
            var snappedTarget = RotationUtils.snapToSensitivity(target, current);
            float minimumStep = (float) RotationUtils.sensitivityStep();
            if (snapped.yaw() == current.yaw() && snappedTarget.yaw() != current.yaw()) {
                yawStep = Math.copySign(minimumStep, yawDelta);
            }
            if (snapped.pitch() == current.pitch() && snappedTarget.pitch() != current.pitch()) {
                pitchStep = Math.copySign(minimumStep, pitchDelta);
            }
        }
        return new Rotation(current.yaw() + yawStep, current.pitch() + pitchStep);
    }

    private float speedVariance() {
        return humanize.get() ? 0.75f + 0.25f * RANDOM.nextFloat() : 1f;
    }

    private float rotationStep(float difference) {
        return Math.abs(difference) <= 0.001f ? difference : difference * (speed.get() / 100f) * speedVariance();
    }

    private float degreesPerTick() {
        return MAX_DEGREES_PER_TICK * speed.get() / 100f * speedVariance();
    }
}
