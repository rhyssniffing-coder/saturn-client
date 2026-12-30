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
 * Beta clicker with bounded local timing.
 *
 * <p>Only the normal attack action is used. Delays stay inside the configured
 * millisecond range; no bypass is claimed.</p>
 */
public final class ClickerModule extends Module {
    private final MillisecondsSetting minDelay = addSetting(new MillisecondsSetting("Min delay", 80, 20, 500));
    private final MillisecondsSetting maxDelay = addSetting(new MillisecondsSetting("Max delay", 140, 20, 1000));
    private final IntSetting jitter = addSetting(new IntSetting("Jitter (ms)", 25, 0, 200));
    private final BooleanSetting waitForCooldown = addSetting(new BooleanSetting("Wait for cooldown", true));
    private final BooleanSetting requireHold = addSetting(new BooleanSetting("Require hold", true));
    private final BooleanSetting playersOnly = addSetting(new BooleanSetting("Players only", true));

    private long nextClick = Long.MAX_VALUE;

    public ClickerModule() {
        super("Clicker", "Keeps hitting while you hold attack, each time your weapon is fully charged. Turn off Wait for cooldown for fast clicking on old-combat servers.", Category.COMBAT);
    }

    @Override
    protected void onEnable() {
        nextClick = 0;
    }

    @Override
    protected void onDisable() {
        nextClick = Long.MAX_VALUE;
    }

    @Override
    public void tickInput(Minecraft client) {
        var player = client.player;
        if (!isEnabled() || player == null || client.level == null || client.gameMode == null
                || player.isSpectator() || player.isHandsBusy() || !Gameplay.canAct(client)) {
            return;
        }
        if (requireHold.get() && !client.options.keyAttack.isDown()) {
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
        Rotation rotation = SaturnClient.ROTATIONS.packetRotation();
        if (rotation == null) {
            rotation = new Rotation(player.getYRot(), player.getXRot());
        }
        var hit = RotationRaycast.entities(rotation, player.entityInteractionRange(), Targets::pickable);
        var entity = hit == null ? null : hit.getEntity();
        boolean eligible = entity != null && entity.isAlive()
                && (!playersOnly.get() || Targets.attackable(client, entity));
        if (eligible && AttackUtils.attack(client, entity)) {
            CombatLabState.report("Clicker", "Attack", CombatLabState.Phase.ATTACK,
                    entity.getName().getString(), -1, "normal action");
        }
        nextClick = now + ClickTiming.nextDelayNanos(minDelay.get(), maxDelay.get(), jitter.get());
    }
}
