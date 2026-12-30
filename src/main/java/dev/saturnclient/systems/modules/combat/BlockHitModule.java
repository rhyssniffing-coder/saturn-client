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
 * Beta block-hit timing through ordinary use-key transitions.
 *
 * <p>The original use-key state is captured before the first simulated press and
 * restored on release or disable. No extra packets are written and no bypass is
 * claimed.</p>
 */
public final class BlockHitModule extends Module {
    /** A shield only blocks a quarter of a second after the key goes down; give up if it never does. */
    private static final int SHIELD_WAIT_TICKS = 12;
    private final BooleanSetting shieldOnly = addSetting(new BooleanSetting("Shield only", true));
    private final IntSetting holdTicks = addSetting(new IntSetting("Hold ticks", 2, 1, 10));
    private final IntSetting cooldown = addSetting(new IntSetting("Cooldown (ticks)", 4, 1, 40));

    private long ticks;
    private long nextBlockTick;
    private long releaseTick = -1;
    private boolean pressed;
    private boolean waitingForShield;
    private boolean originalUseDown;

    public BlockHitModule() {
        super("Block Hit", "Raises your shield after each hit, keeps it up for the hold time once it really blocks, then lowers it.", Category.COMBAT);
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
        if (!pressed) {
            originalUseDown = client.options.keyUse.isDown();
        }
        client.options.keyUse.setDown(true);
        pressed = true;
        waitingForShield = player.getMainHandItem().is(Items.SHIELD) || player.getOffhandItem().is(Items.SHIELD);
        releaseTick = ticks + (waitingForShield ? SHIELD_WAIT_TICKS : holdTicks.get());
        CombatLabState.report("BlockHit", "Press", CombatLabState.Phase.ATTACK,
                entityId > 0 ? "#" + entityId : "-", -1, "use key down");
    }

    private void release(Minecraft client) {
        if (!pressed) {
            return;
        }
        client.options.keyUse.setDown(originalUseDown);
        pressed = false;
        waitingForShield = false;
        releaseTick = -1;
        nextBlockTick = ticks + cooldown.get();
        CombatLabState.report("BlockHit", "Release", CombatLabState.Phase.RESTORE,
                "-", -1, originalUseDown ? "use key down" : "use key up");
    }

    @Override
    protected void onEnable() {
        pressed = false;
        waitingForShield = false;
        originalUseDown = false;
        releaseTick = -1;
        nextBlockTick = 0;
    }

    @Override
    protected void onDisable() {
        release(Minecraft.getInstance());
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
    }

    @Override
    public void tickInput(Minecraft client) {
        if (pressed && waitingForShield && client.player != null && client.player.isBlocking()) {
            waitingForShield = false;
            releaseTick = ticks + holdTicks.get();
        }
        if (pressed && ticks >= releaseTick) {
            release(client);
        }
    }
}
