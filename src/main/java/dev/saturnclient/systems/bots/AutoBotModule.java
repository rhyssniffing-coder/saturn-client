package dev.saturnclient.systems.bots;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.stars.BotUnlock;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** Runs the bot that fits the kit best and changes over when the kit runs out. Every bot keeps its own settings. */
public final class AutoBotModule extends Module {
    private static final int CHECK_TICKS = 10;
    private static AutoBotModule running;

    private static final String OFTEN = "Often";
    private static final String NORMAL = "Normal";
    private static final String RARELY = "Rarely";

    private final ModeSetting switching = addSetting(new ModeSetting("Switch bots", NORMAL, OFTEN, NORMAL, RARELY));
    private final Set<PvpBotModule> broken = Collections.newSetFromMap(new IdentityHashMap<>());
    private PvpBotModule current;
    private LocalPlayer player;
    private ClientLevel level;
    private int switchedAt;

    public AutoBotModule() {
        super("Auto Bot", "Picks the unlocked bot that fits your kit and switches mid-fight when the kit changes.", Category.BOTS);
    }

    @Override
    public boolean locked() {
        return BotUnlock.locked(this);
    }

    static boolean running() {
        return running != null;
    }

    static void stopRunning() {
        if (running != null) running.setEnabled(false);
    }

    @Override
    protected void onEnable() {
        var client = Minecraft.getInstance();
        player = client.player;
        level = client.level;
        if (player == null || level == null) {
            setEnabled(false);
            return;
        }
        running = this;
        broken.clear();
        current = null;
        var best = best(client);
        if (best != null) start(client, best);
    }

    @Override
    protected void onDisable() {
        if (running == this) running = null;
        PvpBotModule bot = current;
        current = null;
        if (bot != null) BotLoadout.toggle(bot, false);
        player = null;
        level = null;
        broken.clear();
    }

    @Override
    public void tick(Minecraft client) {
        if (client.player != player || client.level != level) {
            player = client.player;
            level = client.level;
            broken.clear();
            switchedAt = player.tickCount - pause();
        }
        if (!player.isAlive()) return;
        PvpBotModule active = PvpBotModule.active();
        if (current != null && active != current) {
            // A bot with errors is left out; any other change was the player's choice.
            if (active == null && !current.healthy()) broken.add(current);
            else {
                current = null;
                setEnabled(false);
                return;
            }
            current = null;
        } else if (current == null && active != null) {
            setEnabled(false);
            return;
        }
        if (player.tickCount % CHECK_TICKS != 0) return;
        PvpBotModule best = best(client);
        if (best == null || best == current) return;
        if (current != null && (current.busy(client) || player.tickCount - switchedAt < pause())) return;
        start(client, best);
    }

    private void start(Minecraft client, PvpBotModule bot) {
        PvpBotModule previous = current;
        current = null;
        if (previous != null) BotLoadout.toggle(previous, false);
        BotLoadout.toggle(bot, true);
        if (!bot.isEnabled()) {
            broken.add(bot);
            return;
        }
        current = bot;
        switchedAt = client.player.tickCount;
    }

    private int pause() {
        return switch (switching.get()) {
            case OFTEN -> 20;
            case RARELY -> 200;
            default -> 60;
        };
    }

    /** How much better another bot has to fit before it takes over. */
    private int advantage() {
        return switch (switching.get()) {
            case OFTEN -> 0;
            case RARELY -> 25;
            default -> 10;
        };
    }

    private PvpBotModule best(Minecraft client) {
        PvpBotModule best = null;
        int bestScore = 0;
        for (Module module : SaturnClient.MODULES.modules()) {
            if (!(module instanceof PvpBotModule bot) || bot.locked() || broken.contains(bot)) continue;
            int score = bot.suitability(client);
            if (score > 0 && bot == current) score += advantage();
            if (score > bestScore) {
                bestScore = score;
                best = bot;
            }
        }
        return best;
    }
}
