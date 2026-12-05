package dev.saturnclient.audio;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;

/** One-line UI sound playback for GUI screens. */
public final class UiSounds {
    private UiSounds() {
    }

    public static void play(SoundEvent event) {
        play(event, 1.0f);
    }

    public static void play(SoundEvent event, float pitch) {
        try {
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(event, pitch));
        } catch (RuntimeException ignored) {
        }
    }
}
