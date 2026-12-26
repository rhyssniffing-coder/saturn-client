package dev.saturnclient.events;

import net.minecraft.client.Minecraft;

/** You clicked attack without an entity under the crosshair. Cancel it when the swing was used elsewhere. */
public final class MissedSwingEvent extends CancellableEvent {
    private final Minecraft client;

    public MissedSwingEvent(Minecraft client) {
        this.client = client;
    }

    public Minecraft client() {
        return client;
    }
}
