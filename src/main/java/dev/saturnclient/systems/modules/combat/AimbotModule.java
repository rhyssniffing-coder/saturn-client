package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.settings.RaycastSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.combat.TargetFinder;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.rotation.RotationSettings;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

public final class AimbotModule extends Module {
    private final IntSetting range = addSetting(new IntSetting("Range", 3, 1, 6));
    private final IntSetting fov = addSetting(new IntSetting("FOV", 360, 10, 360));
    private final RotationSettings rotations = new RotationSettings(this::addSetting);
    private final RaycastSetting raycast = addSetting(new RaycastSetting());
    private final PercentSetting aimInset = addSetting(new PercentSetting("Aim inset", 25));
    private final ModeSetting aimMode = addSetting(new ModeSetting("Aim mode", "Multipoint", "Multipoint", "Head"));
    private final dev.saturnclient.settings.BooleanSetting weaponOnly = addSetting(new dev.saturnclient.settings.BooleanSetting("Weapon Only", true));

    public AimbotModule() {
        super("AimBot", "Rotates toward valid targets using the configured target selection, angle limits, and smoothing.", Category.COMBAT);
        aimInset.visibleWhen(() -> aimMode.get().equals("Multipoint"));
    }

    @Override
    public void tick(Minecraft client) {
        var target = target(client);
        if (target == null) return;
        SaturnClient.TARGETS.report(target);
        var eyes = client.player.getEyePosition();
        rotations.request(client, RotationUtils.lookAt(eyes, aimPoint(target, eyes)), 1);
    }

    @Override
    protected void onDisable() {
        SaturnClient.ROTATIONS.clear();
    }

    private Player target(Minecraft client) {
        if (!Gameplay.canAct(client)) return null;
        if (weaponOnly.get() && !isWeapon(client)) return null;
        var player = client.player;
        var eyes = player.getEyePosition();
        double maxDistance = range.get() * range.get();
        return TargetFinder.nearest(client, raycast.target(), target -> {
            if (target == player || TargetFinder.hitboxDistanceSqr(eyes, target) > maxDistance) return false;
            var point = aimPoint(target, eyes);
            return eyes.distanceToSqr(point) >= 1.0e-8 && Math.abs(RotationUtils.yawDifference(
                    player.getYRot(), RotationUtils.lookAt(eyes, point).yaw())) <= fov.get() / 2f;
        }, target -> TargetFinder.hitboxDistanceSqr(eyes, target));
    }

    private static boolean isWeapon(Minecraft client) {
        var stack = client.player.getItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND);
        if (stack.isEmpty()) return false;
        var item = stack.getItem();
        var name = item.getDescriptionId().toLowerCase();
        return name.contains("sword") || name.contains("axe") || name.contains("mace")
                || name.contains("spear") || name.contains("trident");
    }

    private Vec3 aimPoint(Player target, Vec3 eyes) {
        boolean multipoint = aimMode.get().equals("Multipoint");
        return AttackUtils.aimPoint(target, eyes, aimMode.get().equals("Head"), multipoint ? aimInset.get() / 200.0 : 0);
    }
}
