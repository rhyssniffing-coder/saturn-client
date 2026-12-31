package dev.saturnclient.audio;

import dev.saturnclient.SaturnClient;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

/** GUI sound events (made for Saturn Client, all in one key). */
public final class SaturnSounds {
    public static final SoundEvent CLICK = register("ui.click");
    public static final SoundEvent HOVER = register("ui.hover");
    public static final SoundEvent TOGGLE_ON = register("ui.toggle_on");
    public static final SoundEvent TOGGLE_OFF = register("ui.toggle_off");
    public static final SoundEvent SLIDER = register("ui.slider");
    public static final SoundEvent TAB = register("ui.tab");
    public static final SoundEvent PANEL_OPEN = register("ui.panel_open");
    public static final SoundEvent PANEL_CLOSE = register("ui.panel_close");
    public static final SoundEvent KEY_LATCH = register("ui.key_latch");
    public static final SoundEvent REJECT = register("ui.reject");
    /** A bot waking up and going to sleep, and one figure making room for the next. */
    public static final SoundEvent BOT_ON = register("ui.bot_on");
    public static final SoundEvent BOT_OFF = register("ui.bot_off");
    public static final SoundEvent SWIPE = register("ui.swipe");

    private static SoundEvent register(String name) {
        Identifier id = SaturnClient.id(name);
        return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
    }

    /** Called during client init so the static registrations run. */
    public static void registerAll() {
    }

    private SaturnSounds() {
    }
}
