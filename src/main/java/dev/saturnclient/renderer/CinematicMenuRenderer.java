package dev.saturnclient.renderer;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.client.CinematicMenuModule;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.resources.Identifier;

import org.joml.Matrix3x2f;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Draws the custom Saturn title screen over the vanilla widgets, which keep their actions. */
public final class CinematicMenuRenderer {
    private static final Identifier SATURN_SKY = SaturnClient.id("icons/saturn-sky.png");
    private static final Map<AbstractWidget, SpringAnimation> HOVERS = new IdentityHashMap<>();

    private static final FrameClock CLOCK = new FrameClock();
    private static final SpringAnimation SLIDER = new SpringAnimation();
    private static boolean sliderOpen;
    private static boolean suppressVanillaWidgets;
    private static float elapsed;
    private static float nebulaDockX;
    private static float nebulaDockY;
    private static float nebulaDockW;
    private static float nebulaDockH;

    private CinematicMenuRenderer() {
    }

    /** Called between the custom menu pass and the vanilla widget extraction. */
    public static void beginVanillaSuppression() {
        suppressVanillaWidgets = true;
    }

    public static void endVanillaSuppression() {
        suppressVanillaWidgets = false;
    }

    /** Vanilla widgets are redrawn in the Saturn style; third-party widgets are untouched. */
    public static boolean suppressVanillaWidget(AbstractWidget widget) {
        return suppressVanillaWidgets && (ObservatoryMenuRenderer.manages(widget)
                || isVanillaWidget(widget) && !passthrough(widget));
    }

    private static boolean isVanillaWidget(AbstractWidget widget) {
        return widget.getClass().getName().startsWith("net.minecraft.");
    }

    /** Icon-only buttons and the Mods button keep their vanilla appearance/text. */
    private static boolean passthrough(AbstractWidget widget) {
        if (widget instanceof SpriteIconButton) {
            return true;
        }
        var message = widget.getMessage();
        return message != null && "Mods".equalsIgnoreCase(message.getString());
    }

    public static void render(TitleScreen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        CinematicMenuModule module;
        try {
            module = dev.saturnclient.SaturnClient.MODULES.get(CinematicMenuModule.class);
        } catch (RuntimeException missing) {
            return;
        }
        if (module.observatory()) {
            ObservatoryMenuRenderer.render(screen, graphics, module, mouseX, mouseY);
            return;
        }
        ObservatoryMenuRenderer.deactivate();
        String scene = module.scene();

        float delta = CLOCK.nextDelta();
        elapsed += delta;
        float width = graphics.guiWidth();
        float height = graphics.guiHeight();

        MenuBackdrop.render(graphics, true);
        try (Renderer2D renderer = new Renderer2D(graphics, TextRenderer.Font.HITMARKER)) {
            if (module.proceduralScene()) {
                drawScene(renderer, module, width, height, mouseX, mouseY);
            } else {
                drawCoolGradient(renderer, width, height);
                drawWeather(renderer, module, width, height);
            }
            drawSkySaturn(renderer, module, width, height);
            drawHeader(renderer, width, height, delta);
            for (var listener : screen.children()) {
                if (listener instanceof AbstractWidget widget && widget.isVisible()
                        && isVanillaWidget(widget) && !passthrough(widget)) {
                    drawButton(renderer, widget, module, mouseX, mouseY, delta);
                }
            }
            drawEarphones(renderer, module, width, height, mouseX, mouseY, delta);
            drawGrain(renderer, module, width, height);
        }
    }

    /** Cool indigo/navy wash fallback. */
    private static void drawCoolGradient(Renderer2D renderer, float width, float height) {
        renderer.gradient(0, 0, width, height,
                0xD90D1024, 0xE014132E, 0x8FE5D2EA, 0x9C10142B);
    }

    /** Original procedural menu scenes. No assets are downloaded or copied. */
    private static void drawScene(Renderer2D renderer, CinematicMenuModule module,
                                  float width, float height, int mouseX, int mouseY) {
        String scene = module.scene();
        int topLeft = 0xFF0C1024;
        int bottomLeft = 0xFF11162E;
        int bottomRight = 0xFF241A36;
        int topRight = 0xFF0A0C18;
        switch (scene) {
            case "Rain" -> {
                bottomLeft = 0xFF13253C;
                bottomRight = 0xFF1B2F4A;
            }
            case "Snow" -> {
                topLeft = 0xFF17223A;
                bottomLeft = 0xFF223150;
                bottomRight = 0xFF2E405E;
            }
            case "Dust" -> {
                topLeft = 0xFF1A140F;
                bottomLeft = 0xFF2A1D12;
                bottomRight = 0xFF452B19;
                topRight = 0xFF17100B;
            }
            case "Stars", "Void" -> {
                topLeft = 0xFF03040A;
                bottomLeft = 0xFF070A16;
                bottomRight = 0xFF0B0A1B;
                topRight = 0xFF020208;
            }
            case "Nebula" -> {
                topLeft = 0xFF03040A;
                bottomLeft = 0xFF070A16;
                bottomRight = 0xFF0B0A1B;
                topRight = 0xFF020208;
            }
            default -> {
            }
        }
        renderer.gradient(0, 0, width, height, topLeft, bottomLeft, bottomRight, topRight);

        float parallaxX = module.parallax() ? ((float) mouseX / Math.max(1, width) - 0.5f) * 32 : 0;
        float parallaxY = module.parallax() ? ((float) mouseY / Math.max(1, height) - 0.5f) * 20 : 0;
        float drift = module.lowMotion() ? 0 : elapsed;
        float centerX = width * 0.5f + parallaxX;
        float centerY = height * 0.5f + parallaxY;

        switch (scene) {
            case "Rain" -> {
                for (int i = 0; i < 90; i++) {
                    float speed = 140 + hash(i + 1100) * 220;
                    float x = hash(i + 2100) * width + parallaxX * 0.4f;
                    float y = (hash(i + 3100) * height + drift * speed) % height;
                    float length = 8 + hash(i + 4100) * 16;
                    renderer.sdf.roundLine(x, y, x - 2, y + length, 1,
                            SaturnStyle.alpha(SaturnStyle.FROST, 0x33));
                }
            }
            case "Snow" -> {
                for (int i = 0; i < 80; i++) {
                    float speed = 14 + hash(i + 1200) * 28;
                    float x = hash(i + 2200) * width + parallaxX * 0.5f
                            + (module.lowMotion() ? 0 : (float) Math.sin(drift + i) * 12);
                    float y = (hash(i + 3200) * height + drift * speed) % height;
                    float radius = 1 + hash(i + 4200) * 2.2f;
                    renderer.sdf.circle(x, y, radius, SaturnStyle.alpha(SaturnStyle.text(), 0x9E));
                }
            }
            case "Dust" -> {
                for (int i = 0; i < 70; i++) {
                    float x = hash(i + 1300) * width + parallaxX * 0.6f
                            + (module.lowMotion() ? 0 : drift * (3 + hash(i + 2300) * 7));
                    x %= width;
                    float y = hash(i + 3300) * height + parallaxY * 0.6f;
                    renderer.sdf.circle(x, y, 0.8f + hash(i + 4300) * 2,
                            SaturnStyle.alpha(SaturnStyle.GOLD, 0x3D));
                }
            }
            case "Stars" -> {
                for (int i = 0; i < 130; i++) {
                    float x = hash(i + 1400) * width + parallaxX * 0.3f;
                    float y = hash(i + 2400) * height + parallaxY * 0.3f;
                    float twinkle = module.lowMotion() ? 0.6f : 0.45f + 0.55f * (float) Math.abs(Math.sin(drift * 0.7f + i));
                    renderer.sdf.circle(x, y, 0.6f + hash(i + 3400) * 1.3f,
                            SaturnStyle.alpha(SaturnStyle.text(), Math.round(255 * twinkle * 0.7f)));
                }
                renderer.sdf.circle(centerX, centerY, Math.min(width, height) * 0.22f,
                        SaturnStyle.alpha(SaturnStyle.accent(), 0x14));
            }
            case "Void" -> {
                float radius = Math.min(width, height) * 0.32f;
                renderer.sdf.circle(centerX, centerY, radius, SaturnStyle.alpha(SaturnStyle.secondary(), 0x18));
                renderer.sdf.circle(centerX, centerY, radius * 0.62f, SaturnStyle.alpha(SaturnStyle.accent(), 0x14));
                if (module.skySaturn()) SaturnStyle.orbit(renderer, centerX, centerY, radius * 0.18f);
            }
            case "Nebula" -> {
                // Subtle animated accent circle
                float nebRadius = Math.min(width, height) * 0.15f;
                renderer.sdf.circle(centerX, centerY, nebRadius, 
                        SaturnStyle.alpha(SaturnStyle.accent(), 0x22));
                
                // Animated nebula drift
                float nebulaDrift = elapsed * 0.05f;
                renderer.textures.image(SATURN_SKY, centerX - nebRadius * 1.5f - nebulaDrift * 10, 
                        centerY - nebRadius * 1.5f, nebRadius * 3, nebRadius * 3, 
                        SaturnStyle.alpha(SaturnStyle.secondary(), 0x30));
            }
            default -> renderer.sdf.circle(centerX, centerY, Math.min(width, height) * 0.3f,
                    SaturnStyle.alpha(SaturnStyle.secondary(), 0x10));
        }
    }

    private static void drawWeather(Renderer2D renderer, CinematicMenuModule module, float width, float height) {
        float rain = module.rainVolume() / 100f;
        int rainAlpha = Math.round(255 * rain * 0.07f);
        if (rainAlpha > 0) {
            int streaks = Math.round(26 * rain);
            for (int i = 0; i < streaks; i++) {
                float speed = 180 + hash(i + 1000) * 180;
                float x = (float) (Math.floor(hash(i + 2000) * width + elapsed * speed * 0.12f) % width);
                float y = (hash(i + 3000) * height + elapsed * speed) % height;
                float length = 6 + hash(i + 4000) * 10;
                renderer.sdf.roundLine(x, y, x - 1.5f, y + length, 1,
                        SaturnStyle.alpha(SaturnStyle.FROST, rainAlpha));
            }
        }
        float pulse = module.thunderPulse();
        if (pulse > 0.01f) {
            renderer.fill(0, 0, width, height,
                    SaturnStyle.alpha(SaturnStyle.FROST, Math.round(16 * pulse)));
        }
    }

    private static void drawGrain(Renderer2D renderer, CinematicMenuModule module, float width, float height) {
        int amount = module.grain();
        if (amount <= 0) return;
        int alpha = Math.min(0x24, amount * 3);
        for (int i = 0; i < amount * 7; i++) {
            float size = 0.7f + hash(i + 5000) * 1.2f;
            renderer.sdf.roundedRect(hash(i + 6000) * width, hash(i + 7000) * height,
                    size, size, 0, SaturnStyle.alpha(SaturnStyle.text(), alpha));
        }
    }

    private static float hash(int value) {
        float noise = (float) Math.sin((value + 1) * 12.9898) * 43758.5453f;
        return noise - (float) Math.floor(noise);
    }

    private static void drawSkySaturn(Renderer2D renderer, CinematicMenuModule module,
                                      float width, float height) {
        if (!module.skySaturn()) {
            return;
        }
        float size = Math.min(width * 0.16f, height * 0.25f);
        float x = width * 0.76f - size * 0.5f;
        float y = height * 0.08f;
        renderer.textures.image(SATURN_SKY, x, y, size, size, 0xD9FFFFFF);
    }

    private static void drawHeader(Renderer2D renderer, float width, float height, float delta) {
        float centerX = width / 2f;
        float y = Math.max(18, height * 0.08f);
        renderer.text.withFont(TextRenderer.Font.HITMARKER)
                .centered("SATURN CLIENT", centerX + 30, y, 34, SaturnStyle.text());
        renderer.text.centered("CINEMATIC EDITION", centerX + 30, y + 34, 11, SaturnStyle.muted());
    }

    private static void drawButton(Renderer2D renderer, AbstractWidget widget, CinematicMenuModule module,
                                   int mouseX, int mouseY, float delta) {
        SpringAnimation hover = HOVERS.computeIfAbsent(widget, ignored -> new SpringAnimation());
        float target = widget.active && (widget.isMouseOver(mouseX, mouseY) || widget.isFocused()) ? 1 : 0;
        float amount = Math.clamp(hover.update(target, 14, 1, delta), 0, 1);
        float x = widget.getX();
        float y = widget.getY();
        float w = widget.getWidth();
        float h = widget.getHeight();
        float radius = Math.min(10, h / 2f);
        float scale = 1 + 0.03f * amount;

        Matrix3x2f pose = renderer.graphics().pose();
        pose.translate(x + w / 2f, y + h / 2f);
        pose.scale(scale);
        pose.translate(-(x + w / 2f), -(y + h / 2f));
        try {
            if (amount > 0.01f) {
                int bloom = SaturnStyle.alpha(SaturnStyle.ring(), Math.round(255 * amount * module.hoverGlow() / 100f * 0.35f));
                renderer.sdf.roundedRect(x - module.hoverBloom() * amount, y - module.hoverBloom() * amount,
                        w + module.hoverBloom() * amount * 2, h + module.hoverBloom() * amount * 2,
                        radius + module.hoverBloom() * amount, bloom);
            }
            int tint = SaturnStyle.alpha(SaturnStyle.panel(), module.glassOpacity() + Math.round(45 * amount));
            float padding = module.blurRadius() / 4f;
            renderer.blur.frostedGlass(renderer, Glass.HUD, x - padding, y - padding,
                    w + padding * 2, h + padding * 2, radius + padding, tint);
            int rim = SaturnStyle.alpha(SaturnStyle.mix(SaturnStyle.text(), SaturnStyle.ring(), amount),
                    Math.round(255 * (0.15f + 0.65f * amount)));
            renderer.sdf.border(x, y, w, h, radius, 1 + amount, rim);
            String label = widget.getMessage().getString();
            renderer.text.centeredInBox(label, x, y, w, h, 14,
                    widget.active ? SaturnStyle.text() : SaturnStyle.muted());
        } finally {
            pose.translate(x + w / 2f, y + h / 2f);
            pose.scale(1 / scale);
            pose.translate(-(x + w / 2f), -(y + h / 2f));
        }
    }

    private static void drawEarphones(Renderer2D renderer, CinematicMenuModule module,
                                      float width, float height, int mouseX, int mouseY, float delta) {
        if (!module.earphoneSlider()) return;
        float hitX = width * module.earphoneX() / 100f;
        float hitY = height * module.earphoneY() / 100f;
        boolean overEarphones = inside(mouseX, mouseY, hitX, hitY, 44, 34);
        sliderOpen = overEarphones || sliderOpen && inside(mouseX, mouseY,
                sliderX(hitX, width), hitY - 8, 124, 28);
        SLIDER.update(sliderOpen ? 1 : 0, 18, 1, delta);
        if (SLIDER.value() < 0.01f) return;

        float x = sliderX(hitX, width);
        float y = hitY - 8;
        int alpha = Math.round(255 * SLIDER.value());
        float padding = module.blurRadius() / 5f;
        renderer.blur.frostedGlass(renderer, Glass.HUD, x - padding, y - padding,
                124 + padding * 2, 28 + padding * 2, 8 + padding,
                SaturnStyle.alpha(SaturnStyle.panel(), alpha));
        renderer.sdf.border(x, y, 124, 28, 8, 1, SaturnStyle.alpha(SaturnStyle.ring(), alpha));
        renderer.text.draw("VOL", x + 8, y + 8, 11, SaturnStyle.alpha(SaturnStyle.muted(), alpha));
        float trackX = x + 38;
        float trackW = 74;
        renderer.sdf.roundedRect(trackX, y + 12, trackW, 4, 2,
                SaturnStyle.alpha(SaturnStyle.track(), alpha));
        renderer.sdf.roundedRect(trackX, y + 12, trackW * module.musicVolume() / 100f, 4, 2,
                SaturnStyle.alpha(SaturnStyle.ring(), alpha));
        renderer.sdf.circle(trackX + trackW * module.musicVolume() / 100f, y + 14, 4,
                SaturnStyle.alpha(SaturnStyle.text(), alpha));
    }

    private static float sliderX(float hitX, float width) {
        return hitX + 54 + 124 > width ? hitX - 132 : hitX + 54;
    }

    private static boolean inside(double mouseX, double mouseY, float x, float y, float w, float h) {
        return mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
    }

    /** Click entry point used by the title screen mixin. */
    public static boolean clicked(net.minecraft.client.input.MouseButtonEvent event, int guiWidth, int guiHeight) {
        if (ObservatoryMenuRenderer.clicked(event)) return true;
        return clicked(event.x(), event.y(), guiWidth, guiHeight);
    }

    public static boolean clicked(double mouseX, double mouseY, int guiWidth, int guiHeight) {
        CinematicMenuModule module;
        try {
            module = dev.saturnclient.SaturnClient.MODULES.get(CinematicMenuModule.class);
        } catch (RuntimeException missing) {
            return false;
        }
        if (!module.earphoneSlider() || !sliderOpen) return false;
        float hitX = guiWidth * module.earphoneX() / 100f;
        float x = sliderX(hitX, guiWidth) + 38;
        float y = guiHeight * module.earphoneY() / 100f + 4;
        if (!inside(mouseX, mouseY, x - 4, y - 8, 82, 24)) return false;
        module.setMusicVolume(Math.round(100 * (float) Math.clamp((mouseX - x) / 74f, 0, 1)));
        return true;
    }

    public static void reset() {
        ObservatoryMenuRenderer.reset();
        HOVERS.clear();
        SLIDER.reset(0);
        sliderOpen = false;
        suppressVanillaWidgets = false;
        elapsed = 0;
        CLOCK.reset();
    }

    private static String getGreeting() {
        int hour = LocalTime.now().getHour();
        if (hour < 6) return "Good night";
        if (hour < 12) return "Good morning";
        if (hour < 18) return "Good afternoon";
        return "Good evening";
    }
}
