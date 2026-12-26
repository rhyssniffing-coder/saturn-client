package dev.saturnclient.renderer;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.client.CinematicMenuModule;
import dev.saturnclient.systems.modules.client.ClickGuiModule;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/** Shared menu backdrop: Observatory/nebula for custom menu, Saturn orbit fallback otherwise. */
public final class MenuBackdrop {
    private static final Identifier LOGO = SaturnClient.id("icons/saturn-mark.png");
    private static final FrameClock CLOCK = new FrameClock();
    private static final SpringAnimation REVEAL = new SpringAnimation();
    private static float elapsed;

    private MenuBackdrop() {
    }

    public static boolean active() {
        CinematicMenuModule cinematic = cinematic();
        if (cinematic != null && cinematic.isEnabled()) return cinematic.customMenu();
        try {
            return SaturnClient.MODULES.get(ClickGuiModule.class).menuBackground().get();
        } catch (RuntimeException ignored) {
            return false;
        }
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
                renderObservatoryBackdrop(graphics, cinematic);
                return;
            }
            reset();
            return;
        }
        try {
            if (!SaturnClient.MODULES.get(ClickGuiModule.class).menuBackground().get()) {
                reset();
                return;
            }
        } catch (RuntimeException ignored) {
            reset();
            return;
        }
        orbit(graphics, title);
    }

    private static void renderObservatoryBackdrop(GuiGraphicsExtractor graphics, CinematicMenuModule module) {
        float delta = CLOCK.nextDelta();
        elapsed += delta;
        float width = graphics.guiWidth();
        float height = graphics.guiHeight();
        ObservatoryPalette target = ObservatoryPalette.named(module.skyTheme(), module.customColorA(), module.customColorB(), module.customColorC());
        ObservatoryMenuRenderer.setPalette(target);
        try (Renderer2D renderer = new Renderer2D(graphics, TextRenderer.Font.INTER_MEDIUM)) {
            float t = module.lowMotion() ? 0 : elapsed;
            float halfW = width / 2 / Math.max(1, height);
            long look = java.util.Arrays.hashCode(new int[] {target.skyTop, target.skyMid, target.skyLow, target.nebulaA,
                    target.nebulaB, target.nebulaC, Math.round(module.starDensity())}) * 8L + 7;
            BackdropCache.SKY.draw(renderer, width, height, look, module.lowMotion(), () -> {
                renderer.gradient(0, 0, width, height * 0.56f,
                        ObservatoryPalette.mix(target.skyTop, target.nebulaC, 0.14f), target.skyMid,
                        ObservatoryPalette.mix(target.skyMid, target.nebulaA, 0.10f), target.skyTop, false);
                renderer.gradient(0, height * 0.56f, width, height * 0.44f, target.skyMid, target.skyLow,
                        ObservatoryPalette.mix(target.skyLow, target.nebulaA, 0.12f),
                        ObservatoryPalette.mix(target.skyMid, target.nebulaA, 0.10f), false);
                SceneShaders.quad(renderer, Pipelines.NEBULA, 0, 0, width, height, -halfW, -0.5f, halfW, 0.5f,
                        ObservatoryPalette.alpha(target.nebulaA, Math.clamp(module.starDensity() / 100f, 0, 1)),
                        target.nebulaB, target.nebulaC, t, false);
            });
            renderer.sdf.shadow(width * 0.5f - width * 0.35f, height * 0.82f, width * 0.7f, height * 0.2f, 0, Math.min(width, height) * 0.18f,
                    ObservatoryPalette.alpha(target.accent, 0.18f));
            float su = Math.min(width / 960f, height / 540f);
            ObservatoryMenuRenderer.renderThemeFeature(renderer, module, width, height, su, t);
        }
    }

    private static void orbit(GuiGraphicsExtractor graphics, boolean title) {
        float delta = CLOCK.nextDelta();
        elapsed += delta;
        float reveal = REVEAL.update(1, 5.5f, 0.9f, delta);
        float width = graphics.guiWidth();
        float height = graphics.guiHeight();
        float scale = 1 + 0.018f * (float) Math.sin(elapsed * 1.25f);
        float size = Math.min(width * (title ? 0.46f : 0.55f), height * (title ? 0.26f : 0.38f)) * scale * (0.96f + 0.04f * reveal);
        float centerY = height * (title ? 0.2f : 0.46f) + 2.5f * (float) Math.sin(elapsed * 0.55f);
        int alpha = Math.round(255 * Math.clamp(reveal, 0, 1));
        try (Renderer2D renderer = new Renderer2D(graphics)) {
            renderer.fill(0, 0, width, height, SaturnStyle.menuBackdrop());
            renderer.sdf.circle(width / 2f, centerY, size * 0.72f, SaturnStyle.alpha(SaturnStyle.panelInset(), 0x80));
            renderer.sdf.circle(width / 2f, centerY, size * 0.66f, SaturnStyle.ringSoft());
            try (var scope = renderer.pushOpacity(0.28f * reveal)) {
                SaturnStyle.orbit(renderer, width / 2f, centerY, size * 0.46f);
            }
            renderer.textures.icon(LOGO, (width - size) / 2f, centerY - size / 2f, size, SaturnStyle.alpha(SaturnStyle.text(), alpha));
        }
    }

    public static void reset() {
        CLOCK.reset();
        REVEAL.reset(0);
        elapsed = 0;
    }
}