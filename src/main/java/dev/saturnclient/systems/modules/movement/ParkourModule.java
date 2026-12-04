package dev.saturnclient.systems.modules.movement;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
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

    public ParkourModule() {
        super("Parkour", "Automatically jumps at block edges while moving.", Category.MOVEMENT);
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
        player.jumpFromGround();
    }
}
