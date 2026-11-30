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
 * Humanized click timing for beta tests.
 *
 * <p>Delays use a bounded triangular distribution instead of a fixed interval.
 * The module only uses the normal attack action at the aimed entity; it is a
 * local mechanical-mismatch aid and claims no bypass.</p>
 */
public final class ClickerModule extends Module {
    private final MillisecondsSetting minDelay = addSetting(new MillisecondsSetting("Min delay", 80, 20, 500));
    private final MillisecondsSetting maxDelay = addSetting(new MillisecondsSetting("Max delay", 140, 20, 1000));
    private final IntSetting jitter = addSetting(new IntSetting("Jitter", 25, 0, 200));
    private final BooleanSetting requireHold = addSetting(new BooleanSetting("Require hold", true));
    private final BooleanSetting playersOnly = addSetting(new BooleanSetting("Players only", true));

    private long nextClick = Long.MAX_VALUE;

    public ClickerModule() {
        super("Clicker", "Humanized click timing using normal attack actions, reducing mechanical mismatches; no bypass claimed.", Category.COMBAT);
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
        Rotation rotation = SaturnClient.ROTATIONS.packetRotation();
        if (rotation == null) {
            rotation = new Rotation(player.getYRot(), player.getXRot());
        }
        var hit = RotationRaycast.entities(rotation, player.entityInteractionRange(), Targets::pickable);
        var entity = hit == null ? null : hit.getEntity();
        boolean eligible = entity != null && entity.isAlive()
                && (!playersOnly.get() || Targets.attackable(client, entity));
        if (eligible && AttackUtils.attack(client, entity)) {
            CombatLabState.report("Clicker attack", CombatLabState.Phase.ATTACK,
                    entity.getName().getString(), -1, "normal action");
        }
        nextClick = now + ClickTiming.nextDelayNanos(minDelay.get(), maxDelay.get(), jitter.get());
    }
}
