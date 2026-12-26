package dev.saturnclient.systems.modules.movement;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * Local jump-timing beta. This adjusts the client's own launch velocity after a charged ground
 * contact; it does not claim to bypass server movement validation.
 */
public final class LongJumpModule extends Module {
    private final IntSetting charge = addSetting(new IntSetting("Charge", 4, 1, 20) {
        @Override
        protected String formatValue(int value) {
            return value == 1 ? "1 tick" : value + " ticks";
        }
    });
    private final IntSetting boost = addSetting(new IntSetting("Boost", 150, 100, 300) {
        @Override
        protected String formatValue(int value) {
            return String.format(Locale.ROOT, "%.2fx", value / 100.0D);
        }
    });
    private final BooleanSetting requireForward = addSetting(new BooleanSetting("Require forward", true));

    /** Ground speed of a sprint, so a jump from standstill still goes somewhere. */
    private static final double MIN_LAUNCH = 0.28;
    private int groundTicks;
    private boolean launched;

    public LongJumpModule() {
        super("Long Jump", "Multiplies your forward speed when you jump after standing on the ground for the charge time.",
                Category.MOVEMENT);
    }

    @Override
    public void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null || !player.isAlive() || player.isPassenger() || player.isFallFlying()) {
            reset();
            return;
        }

        if (player.onGround()) {
            groundTicks = Math.min(groundTicks + 1, charge.get() + 1);
            launched = false;
            return;
        }

        if (launched || groundTicks < charge.get()) {
            groundTicks = 0;
            return;
        }

        // Only a jump counts; walking off a ledge leaves you with no upward speed.
        if (player.getDeltaMovement().y <= 0) {
            groundTicks = 0;
            launched = true;
            return;
        }
        Input input = player.input.keyPresses;
        groundTicks = 0;
        launched = true;
        if (requireForward.get() && !input.forward()) {
            return;
        }

        double yaw = Math.toRadians(player.getYRot());
        double motionX = -Math.sin(yaw);
        double motionZ = Math.cos(yaw);
        Vec3 current = player.getDeltaMovement();
        double strength = Math.max(current.horizontalDistance(), MIN_LAUNCH) * boost.get() / 100.0D;
        player.setDeltaMovement(new Vec3(motionX * strength, Math.max(current.y, 0.35D), motionZ * strength));
    }

    @Override
    protected void onDisable() {
        reset();
    }

    private void reset() {
        groundTicks = 0;
        launched = false;
    }
}
