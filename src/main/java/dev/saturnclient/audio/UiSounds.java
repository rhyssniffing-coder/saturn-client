package dev.saturnclient.audio;

import net.minecraft.core.Holder;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.systems.themes.UserTheme;
import dev.saturnclient.systems.themes.UserThemes;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;

import java.util.HashMap;
import java.util.Map;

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

    private static Object slid;
    private static int slideStep;
    private static long slideAt;
    private static int turn;

    public static void play(SoundEvent event) {
        // Never exactly the same twice in a row: many equal ticks sound like a machine.
        float shift = event == SaturnSounds.HOVER ? .06f : event == SaturnSounds.CLICK ? .03f : 0;
        turn = (turn + 2) % 5;
        play(event, 1 + shift * (turn - 2) / 2);
    }

    /** Ticks that climb with a slider while it is dragged; {@code control} says which one it is. */
    public static void slide(Object control, float fraction) {
        int step = Math.round(Math.clamp(fraction, 0, 1) * 24);
        long now = System.nanoTime();
        if (slid != control) {
            slid = control;
            slideStep = step;
            return;
        }
        if (step == slideStep || now - slideAt < 28_000_000L) return;
        slideStep = step;
        slideAt = now;
        play(SaturnSounds.SLIDER, .8f + .6f * step / 24);
    }

    /** The sounds of the other sets; the game finds them by name, so they need no registration. */
    private static final Map<String, SoundEvent> OTHERS = new HashMap<>();

    private static SoundEvent from(MenuSounds set, SoundEvent event) {
        if (set == MenuSounds.SATURN) return event;
        String path = "ui." + set.key + event.location().getPath().substring(2);
        return OTHERS.computeIfAbsent(path, name -> SoundEvent.createVariableRangeEvent(SaturnClient.id(name)));
    }

    public static void play(SoundEvent event, float pitch) {
        try {
            float volume = VOLUME * SaturnClient.MODULES.get(ClickGuiModule.class).soundVolume();
            if (volume <= 0) return;
            if (UserThemes.inUse()) {
                UserTheme theme = UserThemes.active();
                if (theme.sounds == MenuSounds.SILENT || theme.volume <= 0) return;
                event = from(theme.sounds, event);
                pitch *= theme.pitch;
                volume *= theme.volume;
            }
            Minecraft.getInstance().getSoundManager().play(
                    SimpleSoundInstance.forUI(Holder.direct(event), pitch, volume));
        } catch (RuntimeException ignored) {
        }
    }
}
