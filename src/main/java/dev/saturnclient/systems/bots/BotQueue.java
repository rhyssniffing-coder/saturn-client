package dev.saturnclient.systems.bots;

import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.Minecraft;

/** A bot needs a player to run. One that is switched on in the title screen's menu waits here until a world is joined. */
public final class BotQueue {
    /** Lets the inventory and the players nearby arrive first. */
    private static final int SETTLE_TICKS = 20;
    private static Module waiting;

    private BotQueue() {
    }

    /** Whether switching this module on has to wait for a world. */
    private static boolean needsWorld(Module module) {
        var client = Minecraft.getInstance();
        return module.category() == Category.BOTS && !(module instanceof BotStatusModule) && (client.player == null || client.level == null);
    }

    /** What the switch in the menu does. */
    public static void toggle(Module module) {
        if (waiting(module)) waiting = null;
        else if (!module.isEnabled() && !module.locked() && needsWorld(module)) waiting = module;
        else {
            // Another bot started by hand replaces the waiting one.
            if (module.category() == Category.BOTS && !(module instanceof BotStatusModule)) waiting = null;
            module.toggle();
        }
    }

    public static boolean waiting(Module module) {
        return waiting != null && waiting == module;
    }

    /** What the switch in the menu shows. */
    public static boolean on(Module module) {
        return module.isEnabled() || waiting(module);
    }

    /** Every tick with a player in a world. */
    public static void tick(Minecraft client) {
        if (waiting == null || client.level == null || client.player.tickCount < SETTLE_TICKS || !client.player.isAlive()) return;
        Module module = waiting;
        waiting = null;
        module.setEnabled(true);
    }
}
