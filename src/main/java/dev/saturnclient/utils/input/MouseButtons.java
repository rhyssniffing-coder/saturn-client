package dev.saturnclient.utils.input;

import org.lwjgl.sdl.SDLMouse;

import java.nio.FloatBuffer;

/** Which mouse buttons are held down right now, also while a screen is open. */
public final class MouseButtons {
    private MouseButtons() {
    }

    public static boolean left() {
        return held(SDLMouse.SDL_BUTTON_LEFT);
    }

    public static boolean right() {
        return held(SDLMouse.SDL_BUTTON_RIGHT);
    }

    private static boolean held(int button) {
        int mask = SDLMouse.SDL_GetMouseState((FloatBuffer) null, null);
        return (mask & 1 << button - 1) != 0;
    }
}
