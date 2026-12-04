package dev.saturnclient.systems.modules.player;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.IncomingPacketEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket;

/**
 * Cancels the sign editor packet and closes an already-open sign screen so
 * interacting with signs never interrupts gameplay.
 */
public final class NoSignScreenModule extends Module {
    public NoSignScreenModule() {
        super("No Sign Screen", "Prevents the sign editing screen from opening.", Category.PLAYER);
    }

    @Override
    protected void onEnable() {
        closeSignScreen(Minecraft.getInstance());
    }

    @Override
    public void tick(Minecraft client) {
        closeSignScreen(client);
    }

    @EventHandler
    private void onIncomingPacket(IncomingPacketEvent event) {
        if (isEnabled() && event.packet() instanceof ClientboundOpenSignEditorPacket) {
            event.cancel();
        }
    }

    @EventHandler
    private void onPreTick(PreTickEvent event) {
        if (isEnabled()) closeSignScreen(event.client());
    }

    private static void closeSignScreen(Minecraft client) {
        if (client.gui.screen() instanceof AbstractSignEditScreen) {
            client.gui.setScreen(null);
        }
    }
}
