package dev.saturnclient.systems.modules.movement;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Jumps automatically at the last moment before walking off a block edge: the
 * scan box is the player's own box shifted half a block down and shrunk by the
 * edge distance, and a jump fires the instant no ground collides with it. This
 * mirrors the ground check the movement code itself uses, so slabs, fences and
 * walls are all judged correctly.
 */
public final class ParkourModule extends Module {
    private static final double MIN_MOVEMENT = 0.03;

    private final BooleanSetting onlyIfWPressed = addSetting(new BooleanSetting("Only If W Pressed", false));
    /** Hundredths of a block the scan box is shrunk by; larger values jump earlier. */
    private final IntSetting edgeDistance = addSetting(new IntSetting("Edge Distance", 5, 1, 25));

    /** Walking off a stair or slab is not an edge. */
    private final BooleanSetting skipSteps = addSetting(new BooleanSetting("Skip small drops", true));
    /** Follows the jump ahead and leaves it when it would end in the void or a deep hole. */
    private final BooleanSetting needLanding = addSetting(new BooleanSetting("Only with a landing", true));
    private static final int MAX_AIR_TICKS = 30;
    private static final double SAFE_FALL = 3.5;
    private static final double SMALL_DROP = 1.05;
    private static final double SPRINT_JUMP_BOOST = 0.2;

    public ParkourModule() {
        super("Parkour", "Jumps for you at the last moment before a block edge, when there is somewhere to land.", Category.MOVEMENT);
    }

    @Override
    public void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null || client.level == null) return;
        if (!player.onGround() || player.isInWater() || player.isInLava() || player.onClimbable()) return;
        if (player.isShiftKeyDown() || client.options.keyJump.isDown()) return;
        if (onlyIfWPressed.get() && !client.options.keyUp.isDown()) return;

        Vec3 velocity = player.getDeltaMovement();
        if (Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z) < MIN_MOVEMENT) return;

        double inset = edgeDistance.get() / 100.0;
        AABB scan = player.getBoundingBox().move(0, -0.5, 0).inflate(-inset, 0, -inset);
        for (VoxelShape ignored : client.level.getBlockCollisions(player, scan)) {
            return; // ground still under at least part of the footprint
        }
        if (skipSteps.get() && solid(client, player, player.getBoundingBox()
                .move(velocity.x, 0, velocity.z).expandTowards(0, -SMALL_DROP, 0))) return;
        if (needLanding.get() && !lands(client, player, velocity)) return;
        player.jumpFromGround();
    }

    private static boolean solid(Minecraft client, LocalPlayer player, AABB box) {
        for (VoxelShape ignored : client.level.getBlockCollisions(player, box)) return true;
        return false;
    }

    /** Runs the jump ahead with the speed you have and the keys you hold. */
    private static boolean lands(Minecraft client, LocalPlayer player, Vec3 velocity) {
        double yaw = Math.toRadians(player.getYRot());
        double boost = player.isSprinting() ? SPRINT_JUMP_BOOST : 0;
        double x = velocity.x - Math.sin(yaw) * boost;
        double z = velocity.z + Math.cos(yaw) * boost;
        double length = Math.hypot(x, z);
        double push = player.isSprinting() ? 0.026 : 0.02;
        double y = player.getAttributeValue(Attributes.JUMP_STRENGTH);
        var box = player.getBoundingBox();
        double start = box.minY;
        for (int tick = 0; tick < MAX_AIR_TICKS; tick++) {
            if (!solid(client, player, box.move(x, 0, z).deflate(0, 0.01, 0))) box = box.move(x, 0, z);
            if (y < 0 && solid(client, player, box.expandTowards(0, y, 0).deflate(0.01, 0, 0.01))) return true;
            box = box.move(0, y, 0);
            if (box.minY < start - SAFE_FALL) return false;
            x = x * 0.91 + velocityShare(x, length) * push;
            z = z * 0.91 + velocityShare(z, length) * push;
            y = (y - player.getGravity()) * 0.98;
        }
        return false;
    }

    private static double velocityShare(double part, double length) {
        return length < 1.0e-6 ? 0 : Math.clamp(part / length, -1, 1);
    }
}
