package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.CombatLabState;
import dev.saturnclient.utils.player.Gameplay;

import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Items;

/**
 * Local-only block-hit key simulation with an adaptive cooldown.
 *
 * <p>No extra packets are written; the game receives ordinary use-key press and
 * release transitions. Intended to reduce mechanical mismatches in beta timing
 * tests, with no bypass claim.</p>
 */
public final class BlockHitModule extends Module {
    private final BooleanSetting shieldOnly = addSetting(new BooleanSetting("Shield only", true));
    private final IntSetting holdTicks = addSetting(new IntSetting("Hold ticks", 2, 1, 10));
    private final IntSetting minCooldown = addSetting(new IntSetting("Min cooldown", 2, 1, 20));
    private final IntSetting maxCooldown = addSetting(new IntSetting("Max cooldown", 8, 1, 40));
    private final BooleanSetting adaptive = addSetting(new BooleanSetting("Adaptive", true));

    private long ticks;
    private long lastAttackTick = -1;
    private long nextBlockTick;
    private long releaseTick = -1;
    private int averageGap = -1;
    private int cooldownTicks = 2;
    private boolean pressed;

    public BlockHitModule() {
        super("BlockHit", "Local use-key block timing with adaptive cooldown, reducing mechanical mismatches; no bypass claimed.", Category.COMBAT);
    }

    private void attacked(Minecraft client, int entityId) {
        var player = client.player;
        if (!isEnabled() || player == null || client.level == null || client.gameMode == null
                || player.isSpectator() || player.isUsingItem() || player.isHandsBusy() || !Gameplay.canAct(client)) {
            return;
        }
        if (shieldOnly.get() && !player.getMainHandItem().is(Items.SHIELD)
                && !player.getOffhandItem().is(Items.SHIELD)) {
            return;
        }
        if (ticks < nextBlockTick) {
            return;
        }
        updateCooldown();
        client.options.keyUse.setDown(true);
        pressed = true;
        releaseTick = ticks + holdTicks.get();
        nextBlockTick = ticks + cooldownTicks;
        CombatLabState.report("BlockHit press", CombatLabState.Phase.ATTACK,
                entityId > 0 ? "#" + entityId : "-", -1, "key down");
    }

    private void updateCooldown() {
        if (adaptive.get() && lastAttackTick >= 0) {
            int gap = (int) Math.max(1, ticks - lastAttackTick);
            averageGap = averageGap < 0 ? gap : (averageGap * 2 + gap) / 3;
        }
        int low = Math.min(minCooldown.get(), maxCooldown.get());
        int high = Math.max(minCooldown.get(), maxCooldown.get());
        int target = adaptive.get() && averageGap > 0 ? Math.round(averageGap * 0.5f) : low;
        cooldownTicks = Math.max(low, Math.min(high, target));
        lastAttackTick = ticks;
    }

    private void release(Minecraft client) {
        if (!pressed) {
            return;
        }
        client.options.keyUse.setDown(false);
        pressed = false;
        releaseTick = -1;
        CombatLabState.report("BlockHit release", CombatLabState.Phase.RESTORE, "-", -1, "key up");
    }

    @Override
    protected void onEnable() {
        pressed = false;
        releaseTick = -1;
        lastAttackTick = -1;
        averageGap = -1;
        nextBlockTick = 0;
    }

    @Override
    protected void onDisable() {
        if (pressed) {
            release(Minecraft.getInstance());
        }
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 60)
    private void onAttack(AttackEvent event) {
        attacked(event.client(), event.entityId());
    }

    @EventHandler(priority = 160)
    private void onPreTick(PreTickEvent event) {
        ticks++;
        CombatLabState.tick(ticks);
    }

    @Override
    public void tickInput(Minecraft client) {
        if (pressed && ticks >= releaseTick) {
            release(client);
        }
    }
}
