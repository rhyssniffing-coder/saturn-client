package dev.saturnclient.systems.modules.movement;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * Local flight beta. This only changes how the client interprets its own movement input; it does
 * not grant server-side authority or bypass gameplay validation.
 */
public final class FlyModule extends Module {
    private final ModeSetting mode = addSetting(new ModeSetting("Mode", "Smooth", "Smooth", "Instant"));
    private final IntSetting speed = addSetting(new IntSetting("Speed", 50, 10, 200) {
        @Override
        protected String formatValue(int value) {
            return String.format(Locale.ROOT, "%.2f", value / 100.0D);
        }
    });
    private final IntSetting vertical = addSetting(new IntSetting("Vertical speed", 0, 0, 200) {
        @Override
        protected String formatValue(int value) {
            return value == 0 ? "Same as speed" : String.format(Locale.ROOT, "%.2f", value / 100.0D);
        }
    });
    private final BooleanSetting stopOnGround = addSetting(new BooleanSetting("Stop on ground", true));

    public FlyModule() {
        super("Fly", "Lets you fly: jump goes up, sneak goes down, and you hover when you let go. Servers may pull you back.",
                Category.MOVEMENT);
    }

    @Override
    public void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null || !player.isAlive() || (stopOnGround.get() && player.onGround())) {
            return;
        }

        Input input = player.input.keyPresses;
        float forward = (input.forward() ? 1.0F : 0.0F) - (input.backward() ? 1.0F : 0.0F);
        float strafe = (input.right() ? 1.0F : 0.0F) - (input.left() ? 1.0F : 0.0F);
        double magnitude = Math.sqrt(forward * forward + strafe * strafe);
        if (magnitude > 1.0D) {
            forward /= (float) magnitude;
            strafe /= (float) magnitude;
        }

        float yaw = player.getYRot();
        double sin = Math.sin(Math.toRadians(yaw));
        double cos = Math.cos(Math.toRadians(yaw));
        double motionX = -strafe * cos - forward * sin;
        double motionZ = forward * cos - strafe * sin;
        double motionY = (input.jump() ? 1.0D : 0.0D) - (input.shift() ? 1.0D : 0.0D);
        double length = Math.sqrt(motionX * motionX + motionY * motionY + motionZ * motionZ);

        // No keys held means hovering in place, in both modes.
        Vec3 velocity = length < 0.0001D ? Vec3.ZERO
                : new Vec3(motionX, motionY, motionZ).scale(speed.get() / 100.0D);
        if (vertical.get() > 0) {
            velocity = new Vec3(motionX * speed.get() / 100.0D, motionY * vertical.get() / 100.0D, motionZ * speed.get() / 100.0D);
        }
        if ("Instant".equals(mode.get())) {
            player.setDeltaMovement(velocity);
        } else {
            player.setDeltaMovement(player.getDeltaMovement().lerp(velocity, 0.35D));
        }
    }
}
