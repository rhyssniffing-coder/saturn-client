package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.InputEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.CombatLabState;
import dev.saturnclient.utils.combat.Targets;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Input;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Beta W-Tap / S-Tap input timing with configurable windows.
 *
 * <p>Local input only: no packet writes and no bypass claim. Non-target input
 * bits are preserved.</p>
 */
public final class TapTimingModule extends Module {
    private final ModeSetting mode = addSetting(new ModeSetting("Mode", "WTap", "WTap", "STap"));
    private final PercentSetting chance = addSetting(new PercentSetting("Chance", 100));
    private final IntSetting hurtTime = addSetting(new IntSetting("Hurt time", 10, 0, 10));
    private final IntSetting delay = addSetting(new IntSetting("Delay ticks", 0, 0, 10));
    private final IntSetting release = addSetting(new IntSetting("Release ticks", 2, 1, 10));
    private final BooleanSetting onlyForward = addSetting(new BooleanSetting("Only forward", true));
    private final BooleanSetting onlyGround = addSetting(new BooleanSetting("Only on ground", false));
    private final BooleanSetting requireSprint = addSetting(new BooleanSetting("Require sprint", true));
    private int blockFrom = Integer.MAX_VALUE;
    private int blockUntil = Integer.MIN_VALUE;

    public TapTimingModule() {
        super("TapTiming", "Beta W-Tap / S-Tap input timing that preserves other input bits; no bypass claimed.", Category.COMBAT);
    }

    private void attacked(Minecraft client, int entityId) {
        LocalPlayer player = client.player;
        if (!isEnabled() || player == null || client.level == null || active(player)) {
            return;
        }
        if (!(client.level.getEntity(entityId) instanceof LivingEntity target)
                || target.hurtTime > Math.min(hurtTime.get() + Targets.latencyTicks(client), 10)) {
            return;
        }
        if (requireSprint.get() && !player.isSprinting() || player.isPassenger() || player.isFallFlying()) {
            return;
        }
        if (onlyGround.get() && !player.onGround()) {
            return;
        }
        Input keys = player.input.keyPresses;
        if (onlyForward.get() && (!keys.forward() || keys.backward() || keys.left() || keys.right())) {
            return;
        }
        if (ThreadLocalRandom.current().nextInt(100) >= chance.get()) {
            return;
        }
        int next = player.tickCount + 1 + delay.get();
        blockFrom = next;
        blockUntil = next + release.get();
        CombatLabState.report("TapTiming", mode.get() + " window", CombatLabState.Phase.ATTACK,
                target.getName().getString(), -1, "input only");
    }

    private boolean active(LocalPlayer player) {
        return player.tickCount >= blockFrom && player.tickCount < blockUntil;
    }

    private Input prepareInput(Minecraft client, Input input) {
        LocalPlayer player = client.player;
        if (!isEnabled() || player == null || !active(player)) {
            return input;
        }
        if (mode.get().equals("STap")) {
            return new Input(false, true, input.left(), input.right(),
                    input.jump(), input.shift(), input.sprint());
        }
        return new Input(false, false, input.left(), input.right(),
                input.jump(), input.shift(), input.sprint());
    }

    @Override
    protected void onEnable() {
        reset();
    }

    @Override
    protected void onDisable() {
        reset();
    }

    private void reset() {
        blockFrom = Integer.MAX_VALUE;
        blockUntil = Integer.MIN_VALUE;
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 60)
    private void onAttack(AttackEvent event) {
        attacked(event.client(), event.entityId());
    }

    @EventHandler(priority = 10)
    private void onInput(InputEvent event) {
        event.input(prepareInput(event.client(), event.input()));
    }
}
