package dev.saturnclient.audio;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;

/** One-line UI sound playback for GUI screens. */
public final class UiSounds {
    /**
     * Vanilla's forUI(sound, pitch) hard-codes 0.25 volume, which combined with the
     * per-sound volume in sounds.json made every UI effect practically inaudible.
     * Play at full volume instead; the per-sound JSON still scales each effect.
     */
    private static final float VOLUME = 1.0f;

    private UiSounds() {
    }

    public static void play(SoundEvent event) {
        play(event, 1.0f);
    }

    public static void play(SoundEvent event, float pitch) {
        try {
            Minecraft.getInstance().getSoundManager().play(
                    SimpleSoundInstance.forUI(event, pitch, VOLUME));
        } catch (RuntimeException ignored) {
        }
    }
}
