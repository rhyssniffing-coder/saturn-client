package dev.saturnclient.systems.modules.client;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.StringSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.discord.DiscordRpc;

import net.minecraft.client.Minecraft;

/** Rich presence via Discord's IPC: server, module count, and elapsed time. */
public final class DiscordRpcModule extends Module {
    private final StringSetting applicationId = addSetting(new StringSetting("Application ID", ""));
    private final BooleanSetting showServer = addSetting(new BooleanSetting("Show server", false));
    private final BooleanSetting showModules = addSetting(new BooleanSetting("Show module count", true));
    private final BooleanSetting showElapsed = addSetting(new BooleanSetting("Show elapsed time", true));

    private long joinTimestamp;
    private boolean inGame;

    public DiscordRpcModule() {
        super("Discord RPC", "Shows Saturn Client on your Discord profile. Needs an Application ID from discord.com/developers.", Category.CLIENT);
    }

    @Override
    public boolean runsWithoutPlayer() {
        // Presence should also update in menus; the normal loop stops without a player.
        return true;
    }

    @Override
    protected void onDisable() {
        DiscordRpc.update(applicationId.get(), "", "", 0);
    }

    @Override
    public void tick(Minecraft client) {
        if (!isEnabled() || applicationId.get().isBlank()) {
            return;
        }
        boolean nowInGame = client.player != null;
        if (nowInGame && !inGame) {
            joinTimestamp = System.currentTimeMillis();
        }
        inGame = nowInGame;
        String details = "Saturn Client";
        if (showServer.get() && client.getCurrentServer() != null) {
            details = client.getCurrentServer().ip;
        }
        String state = "";
        if (nowInGame && showModules.get()) {
            long enabled = SaturnClient.MODULES.modules().stream().filter(Module::isEnabled).count();
            state = enabled + " modules enabled";
        }
        long start = showElapsed.get() && nowInGame ? joinTimestamp : 0;
        DiscordRpc.update(applicationId.get(), details, state, start);
    }
}
