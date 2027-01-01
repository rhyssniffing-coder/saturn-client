package dev.saturnclient.systems.modules.player;

import java.util.regex.Pattern;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.settings.IntSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;

/** Rejoins the last server after a disconnect, with a delay and an attempt limit. */
public final class AutoReconnectModule extends Module {
    private final IntSetting delay = addSetting(new IntSetting("Delay (s)", 5, 1, 60));
    private final IntSetting attempts = addSetting(new IntSetting("Attempts", 5, 1, 50));

    /**
     * Kicks that joining again cannot solve. Hammering a server that banned you only makes things worse, and after a
     * login from somewhere else two clients would keep throwing each other out.
     */
    private static final Pattern FINAL = Pattern.compile("\\b(ban|banned|blacklisted)\\b|white-?list|another location"
            + "|already (connected|online|logged)|outdated (client|server)|incompatible", Pattern.CASE_INSENSITIVE);

    private ServerData lastServer;
    private long disconnectedAt;
    private int tries;

    public AutoReconnectModule() {
        super("Auto Reconnect", "Rejoins the last server after a disconnect, unless you were banned, are not whitelisted or joined from somewhere else.", Category.PLAYER);
    }

    @Override
    public boolean runsWithoutPlayer() {
        // After a disconnect there is no player, and the normal module loop
        // stops when client.player is null - without this the module never runs.
        return true;
    }

    @Override
    public void tick(Minecraft client) {
        if (client.getCurrentServer() != null && client.player != null) {
            lastServer = client.getCurrentServer();
            disconnectedAt = 0;
            tries = 0;
            return;
        }
        if (!(client.gui.screen() instanceof DisconnectedScreen) || lastServer == null) {
            disconnectedAt = 0;
            return;
        }
        if (FINAL.matcher(client.gui.screen().getNarrationMessage().getString()).find()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (disconnectedAt == 0) {
            disconnectedAt = now;
            return;
        }
        if (tries >= attempts.get() || now - disconnectedAt < delay.get() * 1000L) {
            return;
        }
        tries++;
        disconnectedAt = 0;
        ServerData info = lastServer;
        
        ConnectScreen.startConnecting(new JoinMultiplayerScreen(new TitleScreen()), client,
                net.minecraft.client.multiplayer.resolver.ServerAddress.parseString(info.ip), info, false, null);
    }
}
