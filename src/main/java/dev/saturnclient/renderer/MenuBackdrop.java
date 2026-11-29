package dev.saturnclient.renderer;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.client.CinematicMenuModule;
import dev.saturnclient.systems.modules.client.ClickGuiModule;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/**
 * The Saturn Client menu backdrop: a bus-stop scene shared by the title screen,
 * server list, and level loading screen so they animate as one continuous visual.
 * When the frame pack is unavailable a procedural bus still moves through the
 * scene, so the menu is never a dead still image.
 */
public final class MenuBackdrop {
    private static final Identifier LOGO = SaturnClient.id("icons/saturn-mark.png");
    private static final FrameClock CLOCK = new FrameClock();
    private static final SpringAnimation REVEAL = new SpringAnimation();
    private static float elapsed;

    private MenuBackdrop() {
    }

    public static boolean active() {
        CinematicMenuModule cinematic = cinematic();
        if (cinematic != null && cinematic.isEnabled()) {
            return cinematic.customMenu();
        }
        return SaturnClient.MODULES.get(ClickGuiModule.class).menuBackground().get();
    }

    private static CinematicMenuModule cinematic() {
        try {
            return SaturnClient.MODULES.get(CinematicMenuModule.class);
        } catch (RuntimeException missing) {
            return null;
        }
    }

    public static void render(GuiGraphicsExtractor graphics, boolean title) {
        CinematicMenuModule cinematic = cinematic();
        if (cinematic != null && cinematic.isEnabled()) {
            if (cinematic.customMenu()) {
                if (cinematic.cinematicSelected()) {
                    busStop(graphics, cinematic, title);
                } else if (cinematic.orbit()) {
                    orbit(graphics, title);
                }
            } else {
                reset();
            }
            return;
        }
        if (!SaturnClient.MODULES.get(ClickGuiModule.class).menuBackground().get()) {
            reset();
            return;
        }
        orbit(graphics, title);
    }

    /** Procedural animation underneath the frame pack, and its visible fallback. */
    private static void busStop(GuiGraphicsExtractor graphics, CinematicMenuModule module, boolean title) {
        float delta = CLOCK.nextDelta();
        elapsed += delta;
        float width = graphics.guiWidth();
        float height = graphics.guiHeight();
        float ground = height * (title ? 0.82f : 0.88f);

        try (Renderer2D renderer = new Renderer2D(graphics)) {
            renderer.gradient(0, 0, width, height,
                    0xFF141128, 0xFF2A1F38, 0xFF2A1F38, 0xFF141128);
            renderer.fill(0, ground, width, height - ground, 0xFF0D0B17);
            renderer.sdf.circle(width * 0.76f, height * 0.15f,
                    Math.min(width, height) * 0.1f, SaturnStyle.alpha(SaturnStyle.GOLD, 0x16));
            shelter(renderer, width, ground, height);
            bus(renderer, width, height, ground);
            rain(renderer, width, height);
        }

        // Opaque JPEG frames cover the procedural layer when loading succeeds.
        if (module.cinematic()) {
            module.renderBackground(graphics, 0, 0, width, height);
        }
    }

    private static void shelter(Renderer2D renderer, float width, float ground, float height) {
        float x = width * 0.12f;
        float roofY = height * 0.46f;
        float shelterW = Math.min(width * 0.24f, 360);
        int frame = SaturnStyle.alpha(0xFF9AA3C7, 0xCC);
        int roof = SaturnStyle.alpha(0xFF24213C, 0xF2);

        renderer.sdf.roundedRect(x - 10, roofY, shelterW + 20, 12, 5, roof);
        renderer.sdf.roundLine(x, roofY + 10, x, ground, 3, frame);
        renderer.sdf.roundLine(x + shelterW, roofY + 10, x + shelterW, ground, 3, frame);
        renderer.sdf.roundLine(x + shelterW * 0.5f, roofY + 10, x + shelterW * 0.5f, ground, 2,
                SaturnStyle.alpha(frame, 0x66));

        float benchY = ground - (ground - roofY) * 0.36f;
        renderer.sdf.roundedRect(x + 16, benchY, shelterW * 0.58f, 9, 4,
                SaturnStyle.alpha(0xFFD9CFE6, 0xB3));
        renderer.sdf.roundLine(x + 24, benchY + 8, x + 28, ground, 3, frame);
        renderer.sdf.roundLine(x + shelterW * 0.5f, benchY + 8, x + shelterW * 0.5f - 4, ground, 3, frame);

        float signX = x + shelterW + 18;
        renderer.sdf.roundLine(signX, roofY + 18, signX, ground, 3, frame);
        renderer.sdf.circle(signX, roofY + 8, 13, SaturnStyle.alpha(SaturnStyle.GOLD, 0xE6));
        renderer.sdf.circle(signX, roofY + 8, 5, SaturnStyle.alpha(0xFF2A1F38, 0xFF));
    }

    private static void bus(Renderer2D renderer, float width, float height, float ground) {
        float cycle = 14f;
        float phase = (elapsed % cycle) / cycle;
        float travel = Math.min(1f, phase / 0.86f);
        float busW = Math.min(width * 0.34f, 480);
        float busH = Math.min(height * 0.16f, 118);
        float busX = width * 1.08f - (width + busW * 1.25f) * travel;
        float busY = ground - busH - height * 0.03f;
        if (busX + busW < -20 || busX > width + 20) return;

        int body = SaturnStyle.alpha(0xFFE7DBE8, 0xF2);
        int window = SaturnStyle.alpha(0xFF1C2038, 0xEE);
        int trim = SaturnStyle.alpha(SaturnStyle.GOLD, 0xE6);
        renderer.sdf.roundedRect(busX, busY, busW, busH, Math.min(18, busH * 0.22f), body);
        renderer.sdf.roundedRect(busX + busW * 0.08f, busY + busH * 0.12f, busW * 0.25f,
                busH * 0.38f, 5, window);
        renderer.sdf.roundedRect(busX + busW * 0.37f, busY + busH * 0.12f, busW * 0.25f,
                busH * 0.38f, 5, window);
        renderer.sdf.roundedRect(busX + busW * 0.66f, busY + busH * 0.12f, busW * 0.25f,
                busH * 0.38f, 5, window);
        renderer.sdf.roundedRect(busX + 4, busY + busH * 0.62f, busW - 8, 3, 2, trim);

        if (phase >= 0.34f && phase <= 0.58f) {
            renderer.sdf.roundLine(busX + busW * 0.64f, busY + busH * 0.58f,
                    busX + busW * 0.64f, busY + busH * 0.92f, 3, trim);
        }

        float wheelR = busH * 0.13f;
        renderer.sdf.circle(busX + busW * 0.24f, busY + busH * 0.92f, wheelR, 0xFF0C0A13);
        renderer.sdf.circle(busX + busW * 0.76f, busY + busH * 0.92f, wheelR, 0xFF0C0A13);
        renderer.sdf.circle(busX + busW * 0.24f, busY + busH * 0.92f, wheelR * 0.45f, trim);
        renderer.sdf.circle(busX + busW * 0.76f, busY + busH * 0.92f, wheelR * 0.45f, trim);
        renderer.sdf.circle(busX + 5, busY + busH * 0.62f, 6,
                SaturnStyle.alpha(0xFFFFD9B0, 0xE6));
        renderer.sdf.circle(busX + busW - 5, busY + busH * 0.62f, 5,
                SaturnStyle.alpha(SaturnStyle.DANGER, 0xCC));
    }

    private static void rain(Renderer2D renderer, float width, float height) {
        for (int i = 0; i < 34; i++) {
            float speed = 220 + hash(i + 100) * 260;
            float x = (hash(i + 200) * width + elapsed * speed * 0.08f) % width;
            float y = (hash(i + 300) * height + elapsed * speed) % height;
            float length = 6 + hash(i + 400) * 10;
            renderer.sdf.roundLine(x, y, x - 1.5f, y + length, 1,
                    SaturnStyle.alpha(SaturnStyle.FROST, 0x18));
        }
    }

    private static float hash(int value) {
        float noise = (float) Math.sin((value + 1) * 12.9898) * 43758.5453f;
        return noise - (float) Math.floor(noise);
    }

    private static void orbit(GuiGraphicsExtractor graphics, boolean title) {
        float delta = CLOCK.nextDelta();
        elapsed += delta;
        float reveal = REVEAL.update(1, 5.5f, 0.9f, delta);

        float width = graphics.guiWidth();
        float height = graphics.guiHeight();
        float scale = 1 + 0.018f * (float) Math.sin(elapsed * 1.25f);
        float size = Math.min(width * (title ? 0.46f : 0.55f), height * (title ? 0.26f : 0.38f))
                * scale * (0.96f + 0.04f * reveal);
        float centerY = height * (title ? 0.2f : 0.46f) + 2.5f * (float) Math.sin(elapsed * 0.55f);
        int alpha = Math.round(255 * Math.clamp(reveal, 0, 1));

        try (Renderer2D renderer = new Renderer2D(graphics)) {
            renderer.fill(0, 0, width, height, SaturnStyle.menuBackdrop());
            renderer.sdf.circle(width / 2f, centerY, size * 0.72f,
                    SaturnStyle.alpha(SaturnStyle.panelInset(), 0x80));
            renderer.sdf.circle(width / 2f, centerY, size * 0.66f, SaturnStyle.ringSoft());
            try (var scope = renderer.pushOpacity(0.28f * reveal)) {
                SaturnStyle.orbit(renderer, width / 2f, centerY, size * 0.46f);
            }
            renderer.textures.icon(LOGO, (width - size) / 2f, centerY - size / 2f, size,
                    SaturnStyle.alpha(SaturnStyle.text(), alpha));
        }
    }

    public static void reset() {
        CLOCK.reset();
        REVEAL.reset(0);
        elapsed = 0;
    }
}
