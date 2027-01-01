package dev.saturnclient.systems.modules.combat;

import net.minecraft.world.entity.LivingEntity;
import dev.saturnclient.utils.combat.TargetChoice;
import dev.saturnclient.settings.ReachSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.settings.RaycastSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.rotation.RotationSettings;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

public final class AimbotModule extends Module {
    private final TargetChoice targets = new TargetChoice(this::addSetting, true);
    private final BooleanSetting whileAttacking = addSetting(new BooleanSetting("Only while attacking", false));
    private final ReachSetting range = addSetting(new ReachSetting("Range", 3, 6));
    private final IntSetting fov = addSetting(new IntSetting("FOV", 360, 10, 360));
    private final RotationSettings rotations = new RotationSettings(this::addSetting);
    private final RaycastSetting raycast = addSetting(new RaycastSetting());
    private final PercentSetting aimInset = addSetting(new PercentSetting("Aim inset", 25));
    private final ModeSetting aimMode = addSetting(new ModeSetting("Aim mode", "Multipoint", "Multipoint", "Head"));
    private final BooleanSetting weaponOnly = addSetting(new BooleanSetting("Weapon Only", true));

    public AimbotModule() {
        super("Aim Bot", "Turns you toward the best target, with your angle limits and smoothing. It only aims, you do the clicking.", Category.COMBAT);
        aimInset.visibleWhen(() -> aimMode.get().equals("Multipoint"));
    }

    @Override
    public void tick(Minecraft client) {
        var target = target(client);
        if (target == null) return;
        if (target instanceof Player player) SaturnClient.TARGETS.report(player);
        var eyes = client.player.getEyePosition();
        rotations.request(client, RotationUtils.lookAt(eyes, aimPoint(target, eyes)), 1);
    }

    @Override
    protected void onDisable() {
        SaturnClient.ROTATIONS.clear();
    }

    private LivingEntity target(Minecraft client) {
        if (!Gameplay.canAct(client)) return null;
        if (weaponOnly.get() && !isWeapon(client)) return null;
        if (whileAttacking.get() && !client.options.keyAttack.isDown()) return null;
        return targets.best(client, range.blocks(), fov.get(), raycast.target(), this::aimPoint);
    }

    private static boolean isWeapon(Minecraft client) {
        return dev.saturnclient.utils.combat.MeleeWeapons.isWeapon(client.player.getMainHandItem());
    }

    private Vec3 aimPoint(LivingEntity target, Vec3 eyes) {
        boolean multipoint = aimMode.get().equals("Multipoint");
        return AttackUtils.aimPoint(target, eyes, aimMode.get().equals("Head"), multipoint ? aimInset.get() / 200.0 : 0);
    }
}
