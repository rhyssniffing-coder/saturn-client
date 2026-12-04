package dev.saturnclient.mixin;

import dev.saturnclient.utils.network.RecentServers;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.TransferState;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Feeds the title screen's "Last Played Server" button. Never changes the connection. */
@Mixin(ConnectScreen.class)
public abstract class ConnectScreenRecentServerMixin {
    @Inject(method = "startConnecting", at = @At("HEAD"), require = 0)
    private static void saturn$recordServer(Screen parent, Minecraft minecraft, ServerAddress address,
                                            ServerData data, boolean quickPlay, TransferState transfer,
                                            CallbackInfo ci) {
        try {
            if (data != null && (data.isRealm() || data.isLan())) return;
            String target = data != null && data.ip != null && !data.ip.isBlank() ? data.ip
                    : address.getHost() + (address.getPort() == 25565 ? "" : ":" + address.getPort());
            RecentServers.record(data != null ? data.name : null, target);
        } catch (RuntimeException ignored) {
            // Bookkeeping only: a failure here must never block joining a server.
        }
    }
}
