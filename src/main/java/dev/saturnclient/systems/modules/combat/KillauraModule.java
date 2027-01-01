package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.settings.RaycastSetting;
import dev.saturnclient.settings.ReachSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.player.MultiActionsModule;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.combat.CriticalHitTiming;
import dev.saturnclient.utils.combat.EnemyRaycast;
import dev.saturnclient.utils.combat.TargetChoice;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.rotation.RotationRaycast;
import dev.saturnclient.utils.rotation.RotationSettings;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Random;

public final class KillauraModule extends Module {
    private final TargetChoice targets = new TargetChoice(this::addSetting, true);
    private final ModeSetting critMode = addSetting(new ModeSetting("Crit mode", "Off", "Off", "Smart", "Strict"));
    private final PercentSetting swordCooldown = addSetting(new PercentSetting("Sword cooldown", 90));
    private final PercentSetting itemCooldown = addSetting(new PercentSetting("Item cooldown", 100));
    private final ReachSetting range = addSetting(new ReachSetting("Range", 3, 6));
    private final IntSetting fov = addSetting(new IntSetting("FOV", 360, 10, 360));
    private final RotationSettings rotations = new RotationSettings(this::addSetting);
    private final RaycastSetting raycast = addSetting(new RaycastSetting());
    private final PercentSetting aimInset = addSetting(new PercentSetting("Aim inset", 25));
    private final ModeSetting aimMode = addSetting(new ModeSetting("Aim mode", "Multipoint", "Multipoint", "Head"));
    private final dev.saturnclient.settings.BooleanSetting weaponOnly = addSetting(new dev.saturnclient.settings.BooleanSetting("Weapon Only", true));
    private final dev.saturnclient.settings.BooleanSetting pauseOnPlace = addSetting(new dev.saturnclient.settings.BooleanSetting("Pause on place", true));
    private static final Random RANDOM = new Random();
    private long ticks;
    private long nextAttackTick;

    public KillauraModule() {
        super("Kill Aura", "Attacks nearby players, hostile mobs or animals, whichever you pick, within the range and angle you set.", Category.COMBAT);
        aimInset.visibleWhen(() -> aimMode.get().equals("Multipoint"));
    }

    @Override
    protected void onDisable() {
        SaturnClient.ROTATIONS.clear();
        CriticalHitTiming.resetSprint();
    }

    @Override
    public void tick(Minecraft client) {
        ticks++;
        if (SaturnClient.MODULES.get(AutoTrapModule.class).trapping(client)) return;
        var target = victim(client);
        if (target == null) return;
        // Weapon Only: no weapon in hand means no attack AND no aim tracking.
        if (weaponOnly.get() && !isWeapon(client)) return;
        if (target instanceof Player player) SaturnClient.TARGETS.report(player);
        var eyes = client.player.getEyePosition();
        rotations.request(client, RotationUtils.lookAt(eyes, aimPoint(target, eyes)), 1);
    }

    @Override
    public void tickInput(Minecraft client) {
        if (SaturnClient.MODULES.get(AutoTrapModule.class).trapping(client)) return;
        if (!Gameplay.canAct(client) || client.gameMode == null || client.player.isHandsBusy() || SlotSelection.isOwned()) {
            return;
        }
        // Grim validates each attack against the last rotation it has RECEIVED.
        // packetRotation can be one transmission ahead of that, so aim the attack
        // ray from the server-known rotation instead - hits wait for the aim to
        // arrive, which also spaces rotate-then-hit apart like a real click.
        var rotation = SaturnClient.ROTATIONS.isSilent() && SaturnClient.ROTATIONS.serverRotation() != null
                ? SaturnClient.ROTATIONS.serverRotation()
                : RotationRaycast.interactionRotation(client, 1);
        var enemy = raycast.target() ? victim(client) : null;
        attack(client, enemy != null ? EnemyRaycast.trace(client, enemy, rotation) : client.hitResult);
    }

    /** The player being attacked, or null when there is none or it is a mob. */
    public Player target(Minecraft client) {
        return victim(client) instanceof Player player ? player : null;
    }

    /** Whoever gets attacked next: a player or one of the chosen kinds of mob. */
    public LivingEntity victim(Minecraft client) {
        if (!isEnabled() || !Gameplay.canAct(client)) return null;
        return targets.best(client, range.blocks(), fov.get(), raycast.target(), this::aimPoint);
    }

    private Vec3 aimPoint(LivingEntity target, Vec3 eyes) {
        boolean multipoint = aimMode.get().equals("Multipoint");
        return AttackUtils.aimPoint(target, eyes, aimMode.get().equals("Head"), multipoint ? aimInset.get() / 200.0 : 0);
    }

    private void attack(Minecraft client, HitResult targetHit) {
        var player = client.player;
        if (ticks < nextAttackTick) return;
        if (!(targetHit instanceof EntityHitResult hit) || !(hit.getEntity() instanceof LivingEntity target)
                || !targets.allows(client, target, true) || !AttackUtils.isInRange(player, hit)) {
            return;
        }
        if (pauseOnPlace.get() && isPlacing(client)) return;
        if (weaponOnly.get() && !isWeapon(client)) return;
        var multiActions = SaturnClient.MODULES.get(MultiActionsModule.class);
        if (player.isUsingItem() && !multiActions.isEnabled()) return;
        if (target instanceof Player enemy) SaturnClient.TARGETS.report(enemy);

        int cooldown = player.getMainHandItem().is(ItemTags.SWORDS) ? swordCooldown.get() : itemCooldown.get();
        if (player.getAttackStrengthScale(0) < cooldown / 100f) return;

        if (!critMode.get().equals("Off")) {
            boolean strict = critMode.get().equals("Strict");
            if (!CriticalHitTiming.canAttack(client, strict, true)) return;
            if (CriticalHitTiming.wouldCritical(player, true)) CriticalHitTiming.stopSprint();
            if (!CriticalHitTiming.canAttack(client, strict, false)) return;
        }

        var stack = player.getMainHandItem();
        if (!stack.isItemEnabled(client.level.enabledFeatures()) || player.cannotAttackWithItem(stack, 0)) return;
        if (player.isUsingItem() && multiActions.attackWhileUsing(client, () -> AttackUtils.attack(client, target))) {
            nextAttackTick = ticks + 1 + RANDOM.nextInt(3);
            return;
        }
        if (player.isUsingItem() && !multiActions.holdsWhileAttacking(player)) return;
        if (AttackUtils.attack(client, target)) {
            // Small randomized gap so attack intervals never sit exactly on the
            // weapon cooldown, which reads as automated to interval statistics.
            nextAttackTick = ticks + 1 + RANDOM.nextInt(3);
        }
    }

    private boolean isPlacing(Minecraft client) {
        if (client.player == null) return false;
        if (!client.options.keyUse.isDown()) return false;
        var stack = client.player.getMainHandItem();
        return !stack.isEmpty() && stack.getItem() instanceof BlockItem;
    }

    private static boolean isWeapon(Minecraft client) {
        return dev.saturnclient.utils.combat.MeleeWeapons.isWeapon(client.player.getMainHandItem());
    }
}
