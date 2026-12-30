package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.MillisecondsSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.combat.ClickTiming;
import dev.saturnclient.utils.combat.CombatLabState;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationRaycast;

import net.minecraft.client.Minecraft;

/**
 * Beta burst clicker with bounded local gaps and rests.
 *
 * <p>A burst is a fixed number of scheduled attempts; each attempt consumes one
 * whether or not a target is hit. Only normal attack actions are used and no
 * bypass is claimed.</p>
 */
public final class BurstClickerModule extends Module {
    private final IntSetting burstSize = addSetting(new IntSetting("Burst size", 3, 1, 10));
    private final MillisecondsSetting gap = addSetting(new MillisecondsSetting("Gap", 60, 10, 500));
    private final MillisecondsSetting rest = addSetting(new MillisecondsSetting("Rest", 800, 100, 5000));
    private final IntSetting jitter = addSetting(new IntSetting("Jitter (ms)", 20, 0, 200));
    private final BooleanSetting waitForCooldown = addSetting(new BooleanSetting("Wait for cooldown", true));
    private final BooleanSetting requireHold = addSetting(new BooleanSetting("Require hold", true));
    private final BooleanSetting playersOnly = addSetting(new BooleanSetting("Players only", true));

    private boolean bursting;
    private int remaining;
    private long nextClick = Long.MAX_VALUE;

    public BurstClickerModule() {
        super("Burst Clicker", "Hits in short bursts with a rest between them. Use Clicker for a steady pace.", Category.COMBAT);
    }

    @Override
    protected void onEnable() {
        reset();
        nextClick = 0;
    }

    @Override
    protected void onDisable() {
        reset();
    }

    private void reset() {
        bursting = false;
        remaining = 0;
        nextClick = Long.MAX_VALUE;
    }

    @Override
    public void tickInput(Minecraft client) {
        var player = client.player;
        if (!isEnabled() || player == null || client.level == null || client.gameMode == null
                || player.isSpectator() || player.isHandsBusy() || !Gameplay.canAct(client)) {
            reset();
            return;
        }
        if (requireHold.get() && !client.options.keyAttack.isDown()) {
            reset();
            nextClick = System.nanoTime();
            return;
        }
        long now = System.nanoTime();
        if (now < nextClick) {
            return;
        }
        if (waitForCooldown.get() && !AttackUtils.fullStrength(player)) {
            return;
        }
        if (!bursting) {
            bursting = true;
            remaining = Math.max(1, burstSize.get());
        }
        // The scheduled attempt is consumed now, regardless of whether it hits.
        remaining--;

        Rotation rotation = SaturnClient.ROTATIONS.packetRotation();
        if (rotation == null) {
            rotation = new Rotation(player.getYRot(), player.getXRot());
        }
        var hit = RotationRaycast.entities(rotation, player.entityInteractionRange(), Targets::pickable);
        var entity = hit == null ? null : hit.getEntity();
        boolean eligible = entity != null && entity.isAlive()
                && (!playersOnly.get() || Targets.attackable(client, entity));
        if (eligible && AttackUtils.attack(client, entity)) {
            CombatLabState.report("BurstClicker", "Burst attack", CombatLabState.Phase.ATTACK,
                    entity.getName().getString(), -1, "normal action");
        }
        if (remaining <= 0) {
            bursting = false;
            nextClick = now + ClickTiming.nextDelayNanos(rest.get(), rest.get(), jitter.get());
        } else {
            nextClick = now + ClickTiming.nextDelayNanos(gap.get(), gap.get(), jitter.get());
        }
    }
}
