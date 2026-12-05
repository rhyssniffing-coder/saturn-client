package dev.saturnclient.renderer;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.client.CinematicMenuModule;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.systems.modules.render.CapeModule;
import dev.saturnclient.utils.network.RecentServers;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;

import org.joml.Matrix3x2fStack;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * "Observatory" title screen: a living nebula sky with twinkling stars and
 * shooting stars, a ringed planet, an observatory telescope with an animated
 * lens glare, a glowing podium with the player's real 3D skin, frosted-glass
 * menu buttons and a dock of circular utility buttons.
 *
 * <p>Every vanilla title widget keeps its real action: it is only moved under
 * the button drawn for it, so keyboard navigation, narration, Essential and
 * Mod Menu keep working. Widgets this class does not recognise are left alone.
 */
public final class ObservatoryMenuRenderer {
    private enum Kind {
        SINGLEPLAYER("Singleplayer"), MULTIPLAYER("Multiplayer"), LAST_PLAYED("Last Played Server"),
        REALMS("Realms"), STACK(""), MOD_MENU("Mod Menu"), MODS("Mods"), COSMETICS("Cosmetics"),
        HUD_EDITOR("HUD Editor"), THEMES("Themes"), SETTINGS("Settings"), LANGUAGE("Language"),
        ACCESSIBILITY("Accessibility"), QUIT("Quit Game"), CREDITS("");

        final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    /** One button on screen: either backed by a real widget or handled here. */
    private static final class Slot {
        final Kind kind;
        final AbstractWidget widget;
        final String label;
        float x, y, w, h;
        boolean separatorBefore;

        Slot(Kind kind, AbstractWidget widget, String label) {
            this.kind = kind;
            this.widget = widget;
            this.label = label;
        }

        boolean inside(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }

        boolean insideCircle(double mx, double my) {
            double dx = mx - (x + w / 2), dy = my - (y + h / 2);
            return dx * dx + dy * dy <= (w / 2 + 1) * (w / 2 + 1);
        }

        boolean active() {
            return widget == null || widget.active;
        }
    }

    private record Star(float x, float y, float radius, float brightness, float speed, float phase,
                        int tint, boolean bright, float depth) {
    }

    private static final class Meteor {
        boolean active;
        float x, y, dx, dy, speed, life, max, length, seed;
        boolean warm;
    }

    private static final Identifier MARK = SaturnClient.id("icons/saturn-mark.png");
    private static final float DEG = (float) Math.PI / 180f;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int TEXT = 0xFFF3F1FF;
    private static final int MUTED = 0xFFA6A9C6;
    private static final int GLASS = 0xFF0B0A1C;
    private static final int DANGER = 0xFFFF6B7A;

    private static final FrameClock CLOCK = new FrameClock();
    private static final Random RANDOM = new Random();
    private static final Set<AbstractWidget> MANAGED = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Map<Kind, SpringAnimation> HOVERS = new EnumMap<>(Kind.class);
    private static final Map<AbstractWidget, SpringAnimation> WIDGET_HOVERS = new IdentityHashMap<>();
    private static final SpringAnimation SPLIT_HOVER = new SpringAnimation();
    private static final SpringAnimation DROPDOWN = new SpringAnimation();
    private static final SpringAnimation ACCOUNT_HOVER = new SpringAnimation();
    private static final SpringAnimation THEME_PILL_HOVER = new SpringAnimation();
    private static final SpringAnimation[] ROW_HOVERS = {
            new SpringAnimation(), new SpringAnimation(), new SpringAnimation(), new SpringAnimation()};
    private static final Meteor[] METEORS = {new Meteor(), new Meteor(), new Meteor(), new Meteor(),
            new Meteor(), new Meteor()};
    private static final ObservatoryPalette PALETTE = new ObservatoryPalette();

    public static void setPalette(ObservatoryPalette palette) {
        PALETTE.copyFrom(palette);
    }
    private static final List<Slot> STACK = new ArrayList<>();
    private static final List<Slot> DOCK = new ArrayList<>();

    private static boolean active;
    private static boolean paletteReady;
    private static float elapsed;
    private static float nextMeteor = 1.2f;
    private static float lookX, lookY;
    private static float parallaxX, parallaxY;
    private static float spinStart = -10;
    private static String toast = "";
    private static float toastTime = -10;
    private static boolean dropdownOpen;
    private static List<RecentServers.Entry> recent;
    private static Star[] stars = new Star[0];
    private static int starKey = -1;
    private static Slot credits;
    private static TitleScreen screen;
    private static String version;
    private static float modelLeft, modelTop, modelRight, modelBottom;
    private static float dropX, dropY, dropW, dropH;
    private static float rowH;
    private static float dropPad;
    private static float dockRight;
    private static float accountX, accountY, accountW, accountH;
    private static float themePillX, themePillY, themePillW, themePillH;

    private ObservatoryMenuRenderer() {
    }

    // ------------------------------------------------------------------ lifecycle

    /** True when a widget is drawn (and positioned) by this menu this frame. */
    public static boolean manages(AbstractWidget widget) {
        return active && MANAGED.contains(widget);
    }

    /** Called when another scene renders so stale widgets are no longer hidden. */
    public static void deactivate() {
        active = false;
        MANAGED.clear();
    }

    public static void reset() {
        deactivate();
        HOVERS.clear();
        WIDGET_HOVERS.clear();
        SPLIT_HOVER.reset(0);
        DROPDOWN.reset(0);
        ACCOUNT_HOVER.reset(0);
        THEME_PILL_HOVER.reset(0);
        for (SpringAnimation row : ROW_HOVERS) row.reset(0);
        for (Meteor meteor : METEORS) meteor.active = false;
        dropdownOpen = false;
        recent = null;
        screen = null;
        elapsed = 0;
        nextMeteor = 1.2f;
        spinStart = -10;
        toastTime = -10;
        CLOCK.reset();
        RecentServers.invalidate();
    }

    // ------------------------------------------------------------------ frame

    public static void render(TitleScreen title, GuiGraphicsExtractor graphics, CinematicMenuModule module,
                              int mouseX, int mouseY) {
        screen = title;
        active = true;
        float delta = CLOCK.nextDelta();
        elapsed += delta;
        boolean still = module.lowMotion();
        float time = still ? 0 : elapsed;
        float width = graphics.guiWidth();
        float height = graphics.guiHeight();
        if (recent == null) recent = RecentServers.menuEntries(4);

        ObservatoryPalette target = ObservatoryPalette.named(module.skyTheme(),
                module.customColorA(), module.customColorB(), module.customColorC());
        if (!paletteReady) {
            PALETTE.set(target);
            paletteReady = true;
        } else {
            PALETTE.approach(target, 1 - (float) Math.exp(-delta * 4.5f));
        }

        float mx = Math.clamp(mouseX / Math.max(1, width) - 0.5f, -0.5f, 0.5f);
        float my = Math.clamp(mouseY / Math.max(1, height) - 0.5f, -0.5f, 0.5f);
        float follow = 1 - (float) Math.exp(-delta * 3.5f);
        boolean parallax = module.parallax();
        parallaxX += ((parallax ? mx : 0) - parallaxX) * follow;
        parallaxY += ((parallax ? my : 0) - parallaxY) * follow;

        float su = Math.min(width / 960f, height / 540f);
        float ui = uiScale(width, height);
        classify(title);
        layout(width, height, ui);

        try (Renderer2D renderer = new Renderer2D(graphics, TextRenderer.Font.INTER_MEDIUM)) {
            drawSky(renderer, width, height);
            drawNebula(renderer, width, height, time, module);
            if (module.aurora()) drawAurora(renderer, width, height, su, time);
            drawStars(renderer, module, width, height, time);
            if (module.constellations()) drawConstellations(renderer, width, height, time);
            if (module.shootingStars() && !still) drawMeteors(renderer, width, height, su, delta);
            drawPlanet(renderer, width, height, su, time);
            float groundY = drawHills(renderer, width, height, su);
            drawThemeFeature(renderer, module, width, height, su, time);
            drawPodium(renderer, module, width, height, su, time, mouseX, mouseY, delta, groundY);
            drawVignette(renderer, width, height);

            float intro = FrameClock.smoothStep(Math.clamp((elapsed - 0.08f) / 0.85f, 0, 1));
            try (var fade = renderer.pushOpacity(intro)) {
                drawHeader(renderer, module, width, height, ui, intro);
                drawStack(renderer, module, ui, mouseX, mouseY, delta, intro);
                drawDock(renderer, module, ui, mouseX, mouseY, delta, intro);
                drawAccountChip(renderer, module, width, ui, mouseX, mouseY, delta);
                drawFooter(renderer, width, height, ui, mouseX, mouseY);
                drawDropdown(renderer, module, ui, mouseX, mouseY, delta);
                drawToast(renderer, width, ui);
            }
            float black = 1 - FrameClock.smoothStep(Math.clamp(elapsed / 0.6f, 0, 1));
            if (black > 0.004f) renderer.fill(0, 0, width, height, ObservatoryPalette.alpha(0xFF000000, black));
        }
    }

    /** 0..1 progress of an entrance that starts {@code start}s after the menu opened. */
    private static float stagger(float start, float duration) {
        return FrameClock.smoothStep(Math.clamp((elapsed - start) / duration, 0, 1));
    }

    private static float easeOutBack(float t) {
        float c1 = 1.70158f, c3 = c1 + 1;
        float u = t - 1;
        return 1 + c3 * u * u * u + c1 * u * u;
    }

    private static float uiScale(float width, float height) {
        float scale = Math.clamp(Math.min(width / 700f, height / 400f), 0.85f, 1.3f);
        return Math.max(0.6f, Math.min(scale, (height - 16) / 252f));
    }

    // ------------------------------------------------------------------ widgets

    private static void classify(TitleScreen title) {
        MANAGED.clear();
        STACK.clear();
        DOCK.clear();
        credits = null;
        Slot singleplayer = null, multiplayer = null, realms = null, settings = null, language = null;
        Slot accessibility = null, quit = null, mods = null;
        List<Slot> generic = new ArrayList<>();
        for (var child : title.children()) {
            if (!(child instanceof AbstractWidget widget) || !widget.visible) continue;
            String key = key(widget.getMessage());
            String text = widget.getMessage() == null ? "" : widget.getMessage().getString();
            boolean vanilla = widget.getClass().getName().startsWith("net.minecraft.");
            Kind kind = switch (key) {
                case "menu.singleplayer" -> Kind.SINGLEPLAYER;
                case "menu.multiplayer" -> Kind.MULTIPLAYER;
                case "menu.online" -> Kind.REALMS;
                case "menu.options" -> Kind.SETTINGS;
                case "menu.quit" -> Kind.QUIT;
                case "title.credits" -> Kind.CREDITS;
                case "modmenu.title" -> Kind.MODS;
                default -> {
                    String lower = key.toLowerCase(Locale.ROOT);
                    if (lower.contains("language")) yield Kind.LANGUAGE;
                    if (lower.contains("accessibility")) yield Kind.ACCESSIBILITY;
                    if ("Mods".equalsIgnoreCase(text.strip())) yield Kind.MODS;
                    yield vanilla ? Kind.STACK : null;
                }
            };
            if (kind == null) continue;
            MANAGED.add(widget);
            Slot slot = new Slot(kind, widget, kind == Kind.STACK ? text : kind.label);
            switch (kind) {
                case SINGLEPLAYER -> singleplayer = slot;
                case MULTIPLAYER -> multiplayer = slot;
                case REALMS -> realms = slot;
                case SETTINGS -> settings = slot;
                case LANGUAGE -> language = slot;
                case ACCESSIBILITY -> accessibility = slot;
                case QUIT -> quit = slot;
                case MODS -> mods = slot;
                case CREDITS -> credits = slot;
                default -> generic.add(slot);
            }
        }
        if (singleplayer != null) STACK.add(singleplayer);
        if (multiplayer != null) STACK.add(multiplayer);
        STACK.add(new Slot(Kind.LAST_PLAYED, null, Kind.LAST_PLAYED.label));
        if (realms != null) STACK.add(realms);
        STACK.addAll(generic);

        DOCK.add(new Slot(Kind.MOD_MENU, null, Kind.MOD_MENU.label));
        if (mods != null) DOCK.add(mods);
        DOCK.add(new Slot(Kind.COSMETICS, null, Kind.COSMETICS.label));
        DOCK.add(new Slot(Kind.HUD_EDITOR, null, Kind.HUD_EDITOR.label));
        DOCK.add(new Slot(Kind.THEMES, null, Kind.THEMES.label));
        int toolsEnd = DOCK.size();
        if (settings != null) DOCK.add(settings);
        if (language != null) DOCK.add(language);
        if (accessibility != null) DOCK.add(accessibility);
        if (DOCK.size() > toolsEnd) DOCK.get(toolsEnd).separatorBefore = true;
        if (quit != null) {
            quit.separatorBefore = true;
            DOCK.add(quit);
        }
    }

    private static String key(Component message) {
        if (message == null) return "";
        if (message.getContents() instanceof TranslatableContents translatable) return translatable.getKey();
        return message.getString();
    }

    private static Slot stackSlot(Kind kind) {
        for (Slot slot : STACK) if (slot.kind == kind) return slot;
        return null;
    }

    private static void layout(float width, float height, float ui) {
        float dockSize = 24 * ui, dockGap = 8 * ui, dockPad = 6 * ui, separator = 12 * ui;
        float dockW = dockPad * 2;
        for (int i = 0; i < DOCK.size(); i++) {
            dockW += dockSize + (i > 0 ? dockGap : 0) + (DOCK.get(i).separatorBefore ? separator : 0);
        }
        float dockH = dockSize + dockPad * 2;
        float dockY = height - 12 * ui - dockH;
        float x = (width - dockW) / 2 + dockPad;
        for (int i = 0; i < DOCK.size(); i++) {
            Slot slot = DOCK.get(i);
            if (i > 0) x += dockGap;
            if (slot.separatorBefore) x += separator;
            place(slot, x, dockY + dockPad, dockSize, dockSize);
            x += dockSize;
        }

        float buttonW = 196 * ui, buttonH = 25 * ui, gap = 6.5f * ui;
        float stackH = STACK.size() * buttonH + Math.max(0, STACK.size() - 1) * gap;
        float headerH = 70 * ui;
        float top = 12 * ui, bottom = dockY - 16 * ui;
        float groupTop = Math.max(top, (top + bottom - headerH - stackH) / 2 - 6 * ui);
        float y = groupTop + headerH;
        for (Slot slot : STACK) {
            place(slot, (width - buttonW) / 2, y, buttonW, buttonH);
            y += buttonH + gap;
        }
        dockRight = (width + dockW) / 2;
    }

    private static void place(Slot slot, float x, float y, float w, float h) {
        slot.x = x;
        slot.y = y;
        slot.w = w;
        slot.h = h;
        if (slot.widget != null) {
            slot.widget.setX(Math.round(x));
            slot.widget.setY(Math.round(y));
            slot.widget.setWidth(Math.max(1, Math.round(w)));
            slot.widget.setHeight(Math.max(1, Math.round(h)));
        }
    }

    // ------------------------------------------------------------------ input

    /** Handles clicks on the buttons drawn by this menu. Returns true when consumed. */
    public static boolean clicked(MouseButtonEvent event) {
        if (!active || screen == null || event.button() != 0) return false;
        double mx = event.x(), my = event.y();
        Minecraft minecraft = Minecraft.getInstance();
        Slot last = stackSlot(Kind.LAST_PLAYED);

        if (dropdownOpen) {
            if (mx >= dropX && mx <= dropX + dropW && my >= dropY && my <= dropY + dropH) {
                int row = (int) Math.floor((my - dropY - dropPad) / Math.max(1, rowH));
                if (recent != null && row >= 0 && row < recent.size()) {
                    click(minecraft);
                    connect(minecraft, recent.get(row));
                }
                return true;
            }
            boolean onSplit = last != null && last.inside(mx, my) && mx >= last.x + last.w - splitWidth(last);
            dropdownOpen = false;
            if (onSplit) {
                click(minecraft);
                return true;
            }
        }

        if (last != null && last.inside(mx, my)) {
            click(minecraft);
            boolean split = mx >= last.x + last.w - splitWidth(last);
            if (recent == null || recent.isEmpty()) {
                Slot multiplayer = stackSlot(Kind.MULTIPLAYER);
                if (multiplayer != null && multiplayer.widget.active) multiplayer.widget.onClick(event, false);
            } else if (split) {
                dropdownOpen = true;
            } else {
                connect(minecraft, recent.getFirst());
            }
            return true;
        }

        for (Slot slot : DOCK) {
            if (slot.widget != null || !slot.insideCircle(mx, my)) continue;
            click(minecraft);
            switch (slot.kind) {
                case MOD_MENU -> openClickGui();
                case COSMETICS -> cycleCosmetic();
                case HUD_EDITOR -> openHudEditor();
                case THEMES -> cycleTheme();
                default -> {
                }
            }
            return true;
        }

        if (mx >= themePillX && mx <= themePillX + themePillW && my >= themePillY && my <= themePillY + themePillH) {
            click(minecraft);
            cycleTheme();
            return true;
        }
        if (mx >= accountX && mx <= accountX + accountW && my >= accountY && my <= accountY + accountH) {
            click(minecraft);
            spinStart = elapsed;
            return true;
        }
        if (mx >= modelLeft && mx <= modelRight && my >= modelTop && my <= modelBottom) {
            spinStart = elapsed;
            return true;
        }
        return false;
    }

    private static void click(Minecraft minecraft) {
        AbstractWidget.playButtonClickSound(minecraft.getSoundManager());
    }

    private static void connect(Minecraft minecraft, RecentServers.Entry entry) {
        dropdownOpen = false;
        if (!ServerAddress.isValidAddress(entry.address())) {
            showToast("Invalid address");
            return;
        }
        ServerData data = new ServerData(entry.name(), entry.address(), ServerData.Type.OTHER);
        ConnectScreen.startConnecting(screen, minecraft, ServerAddress.parseString(entry.address()), data, false, null);
    }

    private static void openClickGui() {
        try {
            ClickGuiModule gui = SaturnClient.MODULES.get(ClickGuiModule.class);
            if (gui.isEnabled()) gui.setEnabled(false);
            gui.setEnabled(true);
        } catch (RuntimeException error) {
            showToast("Mod Menu unavailable");
        }
    }

    private static void openHudEditor() {
        try {
            SaturnClient.MODULES.get(ClickGuiModule.class).openHudEditor();
        } catch (RuntimeException error) {
            showToast("HUD Editor unavailable");
        }
    }

    private static void cycleCosmetic() {
        try {
            CapeModule cape = SaturnClient.MODULES.get(CapeModule.class);
            cape.cycleCosmetic();
            showToast(cape.isEnabled() ? "Cape  \u00b7  " + cape.capeName() : "Cape  \u00b7  Off");
            spinStart = elapsed;
        } catch (RuntimeException error) {
            showToast("Cosmetics unavailable");
        }
    }

    private static void cycleTheme() {
        try {
            CinematicMenuModule module = SaturnClient.MODULES.get(CinematicMenuModule.class);
            module.cycleSkyTheme();
            showToast("Theme  \u00b7  " + module.skyTheme());
        } catch (RuntimeException ignored) {
        }
    }

    private static void showToast(String message) {
        toast = message;
        toastTime = elapsed;
    }

    // ------------------------------------------------------------------ sky

    private static void drawSky(Renderer2D r, float width, float height) {
        ObservatoryPalette p = PALETTE;
        float split = height * 0.56f;
        r.gradient(0, 0, width, split + 1,
                ObservatoryPalette.mix(p.skyTop, p.nebulaC, 0.14f), p.skyMid,
                ObservatoryPalette.mix(p.skyMid, p.nebulaA, 0.10f), p.skyTop, false);
        r.gradient(0, split, width, height - split, p.skyMid, p.skyLow,
                ObservatoryPalette.mix(p.skyLow, p.nebulaA, 0.12f),
                ObservatoryPalette.mix(p.skyMid, p.nebulaA, 0.10f), false);
    }

    private static void drawNebula(Renderer2D r, float width, float height, float time,
                                   CinematicMenuModule module) {
        // Procedural GPU nebula: domain-warped clouds, galactic band, filaments, dust and micro stars.
        float ox = -parallaxX * 0.025f, oy = -parallaxY * 0.025f;
        float halfW = width / 2 / height;
        float stars = Math.clamp(module.starDensity() / 100f, 0, 1);
        sceneShader(r, Pipelines.NEBULA, 0, 0, width, height,
                -halfW + ox, -0.5f + oy, halfW + ox, 0.5f + oy,
                ObservatoryPalette.alpha(PALETTE.nebulaA, stars), PALETTE.nebulaB, PALETTE.nebulaC, time);
        // A soft horizon glow, as if a city of stars sits just below the hills.
        blob(r, width * 0.5f, height * 1.02f, width * 1.2f, height * 0.34f,
                ObservatoryPalette.alpha(PALETTE.accent, 0.20f));
    }

    /**
     * Draws one procedural-shader quad. Local coordinates go to UV3, two extra
     * colours go to the integer UV1/UV2 attributes as 12+12 bits each, and the
     * time goes to UV0 as whole seconds + fraction (see packed_scene.vsh).
     */
    private static void sceneShader(Renderer2D r, com.mojang.renderpearl.api.pipeline.RenderPipeline pipeline,
                                    float x, float y, float w, float h, float lx0, float ly0, float lx1, float ly1,
                                    int colorA, int colorB, int colorC, float time) {
        SceneShaders.quad(r, pipeline, x, y, w, h, lx0, ly0, lx1, ly1, colorA, colorB, colorC, time, false);
    }

    /** Gaussian cloud whose visible size is roughly {@code w} x {@code h}. */
    private static void blob(Renderer2D r, float cx, float cy, float w, float h, int color) {
        float sigma = Math.min(w, h) * 0.28f;
        float coreW = Math.max(1, w - sigma * 3.2f);
        float coreH = Math.max(1, h - sigma * 3.2f);
        r.sdf.shadow(cx - coreW / 2, cy - coreH / 2, coreW, coreH, 0, sigma, color);
    }

    private static void drawAurora(Renderer2D r, float width, float height, float su, float time) {
        int bands = 2;
        int slices = 28;
        float step = width / slices;
        for (int b = 0; b < bands; b++) {
            int colA = b == 0 ? PALETTE.nebulaA : PALETTE.nebulaB;
            int colB = b == 0 ? PALETTE.nebulaB : PALETTE.accent;
            float baseTop = height * (b == 0 ? 0.08f : 0.14f);
            float ribbonH = height * (b == 0 ? 0.23f : 0.18f);
            float phase = b * 2.1f;
            float alphaBase = b == 0 ? 0.14f : 0.10f;
            QuadBatch batch = new QuadBatch(slices * 2);
            for (int i = 0; i < slices; i++) {
                float u0 = i / (float) slices, u1 = (i + 1) / (float) slices;
                float x0 = i * step, x1 = Math.min(width, (i + 1) * step);
                float px0 = x0 - parallaxX * width * 0.012f * (b + 1);
                float px1 = x1 - parallaxX * width * 0.012f * (b + 1);
                float wave0 = (float) Math.sin(u0 * 6.5f + time * 0.35f + phase) * 18 * su
                        + (float) Math.cos(u0 * 11.2f - time * 0.22f + phase) * 8 * su;
                float wave1 = (float) Math.sin(u1 * 6.5f + time * 0.35f + phase) * 18 * su
                        + (float) Math.cos(u1 * 11.2f - time * 0.22f + phase) * 8 * su;
                float env0 = (float) Math.sin(Math.PI * u0);
                float env1 = (float) Math.sin(Math.PI * u1);
                float midY0 = baseTop + ribbonH * 0.55f + wave0;
                float midY1 = baseTop + ribbonH * 0.55f + wave1;
                float botY0 = baseTop + ribbonH + wave0 * 0.6f;
                float botY1 = baseTop + ribbonH + wave1 * 0.6f;
                int tint0 = ObservatoryPalette.mix(colA, colB, (float) (0.5 + 0.5 * Math.sin(u0 * 4.5f + time * 0.25f)));
                int tint1 = ObservatoryPalette.mix(colA, colB, (float) (0.5 + 0.5 * Math.sin(u1 * 4.5f + time * 0.25f)));
                int cMid0 = ObservatoryPalette.alpha(tint0, alphaBase * env0);
                int cMid1 = ObservatoryPalette.alpha(tint1, alphaBase * env1);
                int cTop0 = tint0 & 0xFFFFFF, cTop1 = tint1 & 0xFFFFFF;
                batch.add(px0, baseTop + wave0 * 0.35f, cTop0, px0, midY0, cMid0, px1, midY1, cMid1, px1, baseTop + wave1 * 0.35f, cTop1);
                batch.add(px0, midY0, cMid0, px0, botY0, cTop0, px1, botY1, cTop1, px1, midY1, cMid1);
            }
            batch.flush(r);
        }
    }

    private static void drawConstellations(Renderer2D r, float width, float height, float time) {
        if (stars.length < 12) return;
        List<Star> anchors = new ArrayList<>();
        for (Star s : stars) {
            if (s.y() < 0.58f && (s.bright() || s.radius() > 0.85f)) {
                anchors.add(s);
                if (anchors.size() >= 26) break;
            }
        }
        float maxDist = Math.min(width, height) * 0.16f;
        float maxDistSq = maxDist * maxDist;
        for (int i = 0; i < anchors.size(); i++) {
            Star a = anchors.get(i);
            float ax = a.x() * width - parallaxX * width * 0.02f * a.depth();
            float ay = a.y() * height - parallaxY * height * 0.02f * a.depth();
            int links = 0;
            for (int j = i + 1; j < anchors.size() && links < 2; j++) {
                Star b = anchors.get(j);
                float bx = b.x() * width - parallaxX * width * 0.02f * b.depth();
                float by = b.y() * height - parallaxY * height * 0.02f * b.depth();
                float dx = bx - ax, dy = by - ay;
                float dSq = dx * dx + dy * dy;
                if (dSq > 140 && dSq < maxDistSq) {
                    float fade = 1 - (float) Math.sqrt(dSq) / maxDist;
                    float pulse = 0.65f + 0.35f * (float) Math.sin(time * 0.8f + i * 0.7f);
                    r.sdf.roundLine(ax, ay, bx, by, 0.45f,
                            ObservatoryPalette.alpha(ObservatoryPalette.mix(PALETTE.accent, WHITE, 0.35f), 0.11f * fade * pulse));
                    links++;
                }
            }
        }
    }

    private static void drawStars(Renderer2D r, CinematicMenuModule module, float width, float height, float time) {
        int count = Math.clamp(Math.round(300 * module.starDensity() / 100f * (width * height) / (960f * 540f)), 40, 700);
        int key = count * 31 + Math.round(width) * 7 + Math.round(height);
        if (key != starKey) {
            starKey = key;
            stars = new Star[count];
            for (int i = 0; i < count; i++) {
                float sizeRoll = hash(i * 7 + 3);
                float tintRoll = hash(i * 7 + 4);
                int tint = tintRoll < 0.16f ? 1 : tintRoll < 0.27f ? 2 : tintRoll < 0.33f ? 3 : 0;
                boolean bright = sizeRoll > 0.955f;
                stars[i] = new Star(hash(i * 7 + 1), (float) Math.pow(hash(i * 7 + 2), 1.25),
                        0.32f + (float) Math.pow(sizeRoll, 5) * 0.95f + (bright ? 0.35f : 0),
                        0.45f + hash(i * 7 + 5) * 0.55f, 0.6f + hash(i * 7 + 6) * 2.2f, hash(i * 7 + 8) * 6.283f,
                        tint, bright, 0.2f + sizeRoll * 0.8f);
            }
        }
        for (Star star : stars) {
            float twinkle = 0.55f + 0.45f * (float) Math.sin(time * star.speed() + star.phase());
            float alpha = star.brightness() * (star.bright() ? 0.75f + 0.25f * twinkle : twinkle);
            float x = star.x() * width - parallaxX * width * 0.02f * star.depth();
            float y = star.y() * height - parallaxY * height * 0.02f * star.depth();
            int base = switch (star.tint()) {
                case 1 -> ObservatoryPalette.mix(WHITE, PALETTE.nebulaB, 0.45f);
                case 2 -> ObservatoryPalette.mix(WHITE, PALETTE.nebulaA, 0.35f);
                case 3 -> 0xFFFFE9C9;
                default -> WHITE;
            };
            if (star.bright()) {
                r.sdf.shadow(x - 0.5f, y - 0.5f, 1, 1, 0, 2.4f, ObservatoryPalette.alpha(base, 0.32f * alpha));
                float spike = (3.4f + 2.4f * twinkle) * star.radius();
                int spikeColor = ObservatoryPalette.alpha(base, 0.42f * alpha);
                r.sdf.roundLine(x - spike, y, x + spike, y, 0.45f, spikeColor);
                r.sdf.roundLine(x, y - spike, x, y + spike, 0.45f, spikeColor);
            }
            r.sdf.circle(x, y, star.radius(), ObservatoryPalette.alpha(base, alpha));
        }
    }

    private static void drawMeteors(Renderer2D r, float width, float height, float su, float delta) {
        nextMeteor -= delta;
        if (nextMeteor <= 0) {
            // Mostly single streaks, sometimes a short burst of two or three.
            nextMeteor = RANDOM.nextFloat() < 0.18f ? 0.12f + RANDOM.nextFloat() * 0.25f : 0.9f + RANDOM.nextFloat() * 2.2f;
            for (Meteor meteor : METEORS) {
                if (meteor.active) continue;
                boolean leftward = RANDOM.nextFloat() < 0.7f;
                float angle = (16 + RANDOM.nextFloat() * 22) * DEG;
                meteor.dx = (float) Math.cos(angle) * (leftward ? -1 : 1);
                meteor.dy = (float) Math.sin(angle);
                meteor.x = width * (leftward ? 0.35f + RANDOM.nextFloat() * 0.7f : -0.05f + RANDOM.nextFloat() * 0.6f);
                meteor.y = height * (-0.04f + RANDOM.nextFloat() * 0.32f);
                meteor.speed = (430 + RANDOM.nextFloat() * 380) * Math.max(0.5f, su);
                meteor.max = 0.85f + RANDOM.nextFloat() * 0.75f;
                meteor.length = (80 + RANDOM.nextFloat() * 120) * Math.max(0.5f, su);
                meteor.life = 0;
                meteor.seed = RANDOM.nextFloat() * 1000;
                meteor.warm = RANDOM.nextFloat() < 0.3f;
                meteor.active = true;
                break;
            }
        }
        for (Meteor meteor : METEORS) {
            if (!meteor.active) continue;
            meteor.life += delta;
            meteor.x += meteor.dx * meteor.speed * delta;
            meteor.y += meteor.dy * meteor.speed * delta;
            if (meteor.life >= meteor.max) {
                meteor.active = false;
                continue;
            }
            float fadeIn = FrameClock.smoothStep(Math.clamp(meteor.life / 0.14f, 0, 1));
            float fadeOut = 1 - FrameClock.smoothStep(Math.clamp((meteor.life - (meteor.max - 0.4f)) / 0.4f, 0, 1));
            float alpha = fadeIn * fadeOut;
            float length = meteor.length * Math.min(1, meteor.life / 0.22f);
            float tailX = meteor.x - meteor.dx * length, tailY = meteor.y - meteor.dy * length;
            float nx = -meteor.dy, ny = meteor.dx;
            int trailColor = meteor.warm ? ObservatoryPalette.mix(PALETTE.nebulaA, 0xFFFFD6A8, 0.35f) : PALETTE.nebulaB;
            int glow = ObservatoryPalette.alpha(trailColor, 0.30f * alpha);
            int clearGlow = trailColor & 0xFFFFFF;
            float wide = 2.6f;
            quad(r, tailX, tailY, clearGlow, tailX, tailY, clearGlow,
                    meteor.x - nx * wide, meteor.y - ny * wide, glow, meteor.x + nx * wide, meteor.y + ny * wide, glow);
            float core = 0.85f;
            int head = ObservatoryPalette.alpha(WHITE, 0.95f * alpha);
            quad(r, tailX + nx * 0.05f, tailY + ny * 0.05f, 0x00FFFFFF, tailX - nx * 0.05f, tailY - ny * 0.05f, 0x00FFFFFF,
                    meteor.x - nx * core, meteor.y - ny * core, head, meteor.x + nx * core, meteor.y + ny * core, head);
            r.sdf.shadow(meteor.x - 1, meteor.y - 1, 2, 2, 0, 3.6f, ObservatoryPalette.alpha(trailColor, 0.6f * alpha));
            // Sparks shed along the trail.
            for (int i = 0; i < 7; i++) {
                float along = hash(Math.round(meteor.seed) * 13 + i) * 0.85f;
                float side = (hash(Math.round(meteor.seed) * 17 + i) - 0.5f) * 5;
                float drift = meteor.life * 6;
                float sx = meteor.x - meteor.dx * length * along + nx * side * (0.4f + drift * 0.1f);
                float sy = meteor.y - meteor.dy * length * along + ny * side * (0.4f + drift * 0.1f) + drift * 0.6f;
                float sparkAlpha = alpha * (1 - along) * (0.5f + 0.5f * (float) Math.sin(meteor.life * 30 + i * 2.1f));
                r.sdf.circle(sx, sy, 0.45f, ObservatoryPalette.alpha(ObservatoryPalette.mix(trailColor, WHITE, 0.6f), sparkAlpha));
            }
            float flare = 2.2f + 1.4f * (float) Math.sin(meteor.life * 22);
            int flareColor = ObservatoryPalette.alpha(WHITE, 0.55f * alpha);
            r.sdf.roundLine(meteor.x - flare, meteor.y, meteor.x + flare, meteor.y, 0.3f, flareColor);
            r.sdf.roundLine(meteor.x, meteor.y - flare, meteor.x, meteor.y + flare, 0.3f, flareColor);
            r.sdf.circle(meteor.x, meteor.y, 1.15f, head);
        }
    }

    // ------------------------------------------------------------------ planet

    private static void drawPlanet(Renderer2D r, float width, float height, float su, float time) {
        float radius = 46 * su;
        float cx = width * 0.80f - parallaxX * width * 0.03f;
        float cy = height * 0.205f + (float) Math.sin(time * 0.5f) * 3 * su - parallaxY * height * 0.03f;
        float tilt = -14 * DEG;

        blob(r, cx, cy, radius * 5.4f, radius * 4.2f, ObservatoryPalette.alpha(PALETTE.nebulaA, 0.16f));
        blob(r, cx, cy, radius * 3.4f, radius * 3.4f, ObservatoryPalette.alpha(PALETTE.nebulaB, 0.16f));
        blob(r, cx, cy, radius * 2.5f, radius * 2.5f, ObservatoryPalette.alpha(PALETTE.accent, 0.30f));

        // Planet, rings, mutual shadows, atmosphere and moon in one shader pass, so the
        // front ring is always drawn over the sphere and the moon can pass behind it.
        Matrix3x2fStack pose = r.graphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(cx, cy);
            pose.rotate(tilt);
            float ex = 3.15f, ey = 1.35f;
            sceneShader(r, Pipelines.PLANET, -radius * ex, -radius * ey, radius * ex * 2, radius * ey * 2,
                    -ex, -ey, ex, ey, PALETTE.accent | 0xFF000000,
                    PALETTE.planetLight, PALETTE.planetDark, time);
        } finally {
            pose.popMatrix();
        }
    }

    private static float[] ellipse(float radius, float flat, float angle) {
        return new float[]{(float) Math.cos(angle) * radius, (float) Math.sin(angle) * radius * flat};
    }

    private static float[] ellipseNormal(float flat, float angle) {
        float nx = (float) Math.cos(angle) * flat, ny = (float) Math.sin(angle);
        float len = (float) Math.sqrt(nx * nx + ny * ny);
        return new float[]{nx / len, ny / len};
    }

    // ------------------------------------------------------------------ ground

    private static float backHill(float x, float width, float height, float su) {
        float s = Math.max(su, 0.3f);
        return height * 0.795f + (float) Math.sin(x * 0.0042f / s + 1.3f) * 13 * s
                + (float) Math.sin(x * 0.011f / s + 0.5f) * 6 * s + (float) Math.sin(x * 0.029f / s) * 2.2f * s;
    }

    private static float frontGround(float x, float width, float height, float su) {
        float s = Math.max(su, 0.3f);
        float f = x / Math.max(1, width);
        return height * 0.875f - (float) Math.sin(f * Math.PI) * 5 * s + (float) Math.sin(x * 0.018f / s + 2.1f) * 1.6f * s;
    }

    /** Draws the hills and returns the ground height under the podium. */
    private static float drawHills(Renderer2D r, float width, float height, float su) {
        r.gradient(0, height * 0.66f, width, height * 0.16f, 0x00000000,
                ObservatoryPalette.alpha(PALETTE.accent, 0.14f), ObservatoryPalette.alpha(PALETTE.accent, 0.14f),
                0x00000000, false);
        int count = Math.max(2, (int) Math.ceil(width / 4) + 2);
        float[] xs = new float[count];
        float[] ys = new float[count];
        for (int i = 0; i < count; i++) {
            xs[i] = Math.min(width, i * 4f);
            ys[i] = backHill(xs[i] - parallaxX * width * 0.015f, width, height, su);
        }
        int hill = ObservatoryPalette.mix(PALETTE.skyLow, 0xFF05040C, 0.62f);
        r.area(xs, ys, count, height, hill);
        int hillRim = ObservatoryPalette.mix(hill, PALETTE.accent, 0.30f);
        for (int i = 0; i + 1 < count; i++) r.sdf.roundLine(xs[i], ys[i], xs[i + 1], ys[i + 1], 0.7f, hillRim);
        r.gradient(0, height * 0.74f, width, height * 0.14f, 0x00000000,
                ObservatoryPalette.alpha(PALETTE.nebulaC, 0.14f), ObservatoryPalette.alpha(PALETTE.nebulaC, 0.14f),
                0x00000000, false);

        float[] groundYs = new float[count];
        for (int i = 0; i < count; i++) groundYs[i] = frontGround(xs[i], width, height, su);
        int ground = ObservatoryPalette.mix(PALETTE.skyTop, 0xFF030208, 0.7f);
        r.area(xs, groundYs, count, height, ground);
        int groundRim = ObservatoryPalette.mix(ground, PALETTE.accent, 0.22f);
        for (int i = 0; i + 1 < count; i++) {
            r.sdf.roundLine(xs[i], groundYs[i], xs[i + 1], groundYs[i + 1], 0.6f, groundRim);
        }
        return frontGround(width * 0.835f, width, height, su);
    }

    private static void drawVignette(Renderer2D r, float width, float height) {
        int edge = 0x8C000000;
        int clear = 0x00000000;
        r.gradient(0, 0, width * 0.2f, height, edge, edge, clear, clear, false);
        r.gradient(width * 0.8f, 0, width * 0.2f, height, clear, clear, edge, edge, false);
        r.gradient(0, 0, width, height * 0.14f, 0x66000000, clear, clear, 0x66000000, false);
        r.gradient(0, height * 0.82f, width, height * 0.18f, clear, 0x99000000, 0x99000000, clear, false);
    }

    // ------------------------------------------------------------------ theme feature

    private static final Identifier NARUTO_ART = SaturnClient.id("textures/menu/naruto.png");
    private static final Identifier MIKU_ART = SaturnClient.id("textures/menu/miku.png");
    private static final Identifier ZORO_ART = SaturnClient.id("textures/menu/zoro.png");

    private static void drawThemeFeature(Renderer2D r, CinematicMenuModule module, float width, float height, float su, float time) {
        Identifier image = themeImage(module.skyTheme());
        if (image != null) {
            drawThemeImage(r, image, width, height, su, time, 0.16f, 0.88f, 0.30f, 0.66f, -parallaxX * width * 0.01f);
        } else {
            drawTelescope(r, width, height, su, time);
        }
    }

    /** Draws the themed character image for menu backdrops. */
    public static void renderThemeFeature(Renderer2D r, CinematicMenuModule module, float width, float height, float su, float time) {
        Identifier image = themeImage(module.skyTheme());
        if (image == null) return;
        drawThemeImage(r, image, width, height, su, time, 0.16f, 0.88f, 0.30f, 0.66f, 0);
    }

    private static Identifier themeImage(String theme) {
        return switch (theme) {
            case "Naruto" -> NARUTO_ART;
            case "Miku" -> MIKU_ART;
            case "Zoro" -> ZORO_ART;
            default -> null;
        };
    }

    private static void drawThemeImage(Renderer2D r, Identifier image, float width, float height, float su, float time,
                                       float cxFactor, float bottomFactor, float maxWF, float maxHF, float parallaxOffsetX) {
        float cx = width * cxFactor - parallaxOffsetX;
        float bottom = height * bottomFactor;
        float maxW = width * maxWF;
        float maxH = height * maxHF;
        float bob = (float) Math.sin(time * 0.45f) * 2.5f * su;
        float aspect = 1f;
        try {
            var tex = Minecraft.getInstance().getTextureManager().getTexture(image);
            if (tex != null && tex.getTexture() != null) {
                aspect = tex.getTexture().getWidth(0) / (float) Math.max(1, tex.getTexture().getHeight(0));
            }
        } catch (Exception ignored) {
        }
        float breathe = 1f + 0.006f * (float) Math.sin(time * 0.45f);
        float w = maxW * breathe;
        float h = w / aspect;
        if (h > maxH) { h = maxH * breathe; w = h * aspect; }
        float x0 = cx - w / 2;
        float y0 = bottom - h + bob;

        blob(r, cx, y0 + h * 0.45f, w * 0.95f, h * 0.75f, ObservatoryPalette.alpha(PALETTE.accent, 0.18f));
        blob(r, cx, y0 + h * 0.55f, w * 0.75f, h * 0.55f, ObservatoryPalette.alpha(PALETTE.nebulaA, 0.12f));
        // Grounding contact shadow so the art feels planted in the scene.
        r.sdf.shadow(cx - w * 0.34f, bottom - 4 * su, w * 0.68f, 6 * su, w * 0.34f, 10 * su,
                ObservatoryPalette.alpha(0xFF000010, 0.35f));

        int grid = 24;
        float cellW = w / grid;
        float cellH = h / grid;
        int[][] colors = new int[grid + 1][grid + 1];
        for (int gy = 0; gy <= grid; gy++) {
            for (int gx = 0; gx <= grid; gx++) {
                float fx = gx / (float) grid;
                float fy = gy / (float) grid;
                // Asymmetric dissolve: melts into the nebula on the screen-edge side,
                // keeps the character readable toward the center.
                float leftFade = smoother(fx / 0.22f);
                float rightFade = smoother((1 - fx) / 0.10f);
                float bottomFade = smoother((1 - fy) / 0.20f);
                float topFade = smoother(fy / 0.12f);
                float fade = leftFade * rightFade * bottomFade * topFade;
                // Edges glow toward the theme accent instead of fading to grey.
                float edgeGlow = 1 - Math.min(1f, Math.min(leftFade, rightFade));
                int tint = ObservatoryPalette.mix(WHITE, PALETTE.accent, 0.30f * edgeGlow);
                colors[gy][gx] = ObservatoryPalette.alpha(tint, fade);
            }
        }
        try {
            var tex = Minecraft.getInstance().getTextureManager().getTexture(image);
            if (tex != null && tex.getTextureView() != null) {
                var setup = TextureSetup.singleTexture(tex.getTextureView(),
                        com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().getClampToEdge(com.mojang.renderpearl.api.textures.FilterMode.LINEAR));
                r.submit(RenderPipelines.GUI_TEXTURED, setup, x0, y0, w, h, (vertices, pose) -> {
                    for (int gy = 0; gy < grid; gy++) {
                        for (int gx = 0; gx < grid; gx++) {
                            float ax = x0 + gx * cellW, ay = y0 + gy * cellH;
                            float bx = ax + cellW, by = ay + cellH;
                            float u0 = gx / (float) grid, u1 = (gx + 1) / (float) grid;
                            float v0 = gy / (float) grid, v1 = (gy + 1) / (float) grid;
                            vertices.addVertexWith2DPose(pose, ax, ay).setUv(u0, v0).setColor(colors[gy][gx]);
                            vertices.addVertexWith2DPose(pose, ax, by).setUv(u0, v1).setColor(colors[gy + 1][gx]);
                            vertices.addVertexWith2DPose(pose, bx, by).setUv(u1, v1).setColor(colors[gy + 1][gx + 1]);
                            vertices.addVertexWith2DPose(pose, bx, ay).setUv(u1, v0).setColor(colors[gy][gx + 1]);
                        }
                    }
                });
            }
        } catch (Exception ignored) {
        }
    }

    private static float smooth(float value) {
        float t = Math.clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static float smoother(float value) {
        float t = Math.clamp(value, 0, 1);
        return t * t * t * (t * (t * 6 - 15) + 10);
    }
    private static void drawTelescope(Renderer2D r, float width, float height, float su, float time) {
        float s = su;
        float pivotX = width * 0.155f - parallaxX * width * 0.01f;
        float pivotY = height * 0.635f;
        // Slow sidereal tracking with a gentle settle.
        float angle = (-33 + (float) Math.sin(time * 0.15f) * 1.2f) * DEG;
        int paint = ObservatoryPalette.mix(0xFF1B1D36, PALETTE.nebulaC, 0.22f);
        int paintLight = ObservatoryPalette.mix(0xFF5A5F86, PALETTE.accent, 0.12f);
        int metal = ObservatoryPalette.mix(0xFF17182A, PALETTE.nebulaC, 0.10f);
        int metalLight = ObservatoryPalette.mix(0xFF4A4F6E, PALETTE.accent, 0.10f);
        int chrome = 0xFFB9BED6;
        int brass = 0xFFD2A94E;
        int legColor = 0xFF14152A;
        float lensLocal = 160 * s;
        float lensX = pivotX + (float) Math.cos(angle) * lensLocal;
        float lensY = pivotY + (float) Math.sin(angle) * lensLocal;

        // Starlight gathered by the objective: a faint, shimmering cone toward the sky.
        float beamLen = 300 * s;
        float dirX = (float) Math.cos(angle), dirY = (float) Math.sin(angle);
        float nX = -dirY, nY = dirX;
        float shimmer = 0.75f + 0.25f * (float) Math.sin(time * 0.9f);
        int beam = ObservatoryPalette.alpha(ObservatoryPalette.mix(PALETTE.nebulaB, WHITE, 0.3f), 0.11f * shimmer);
        int beamClear = PALETTE.nebulaB & 0xFFFFFF;
        float farX = lensX + dirX * beamLen, farY = lensY + dirY * beamLen;
        quad(r, lensX - nX * 11 * s, lensY - nY * 11 * s, beam, farX - nX * 70 * s, farY - nY * 70 * s, beamClear,
                farX + nX * 70 * s, farY + nY * 70 * s, beamClear, lensX + nX * 11 * s, lensY + nY * 11 * s, beam);

        // Tripod: two-section legs with clamps, spreader and an eyepiece tray.
        float headY = pivotY + 18 * s;
        float[][] feet = {{pivotX - 42 * s, 0}, {pivotX + 38 * s, 0}, {pivotX + 4 * s, 0}};
        for (float[] foot : feet) foot[1] = frontGround(foot[0], width, height, su) + 1.5f * s;
        r.sdf.shadow(pivotX - 48 * s, feet[2][1] - 2 * s, 92 * s, 5 * s, 2.5f * s, 6 * s, 0x99000000);
        for (int i = 0; i < 3; i++) {
            float[] foot = feet[i];
            boolean rear = i == 2;
            int leg = rear ? ObservatoryPalette.shade(legColor, 0.7f) : legColor;
            float[] knee = lerp(pivotX, headY, foot[0], foot[1], 0.52f);
            r.sdf.roundLine(pivotX, headY, knee[0], knee[1], 4.2f * s, leg);
            r.sdf.roundLine(knee[0], knee[1], foot[0], foot[1], 2.6f * s, ObservatoryPalette.mix(leg, chrome, rear ? 0.12f : 0.28f));
            if (!rear) {
                r.sdf.roundLine(pivotX - 1.1f * s, headY, knee[0] - 1.1f * s, knee[1], 0.9f * s,
                        ObservatoryPalette.alpha(paintLight, 0.75f));
                r.sdf.roundLine(knee[0] - 0.7f * s, knee[1], foot[0] - 0.7f * s, foot[1], 0.6f * s,
                        ObservatoryPalette.alpha(WHITE, 0.35f));
            }
            // Leg clamp.
            r.sdf.roundedRect(knee[0] - 3.4f * s, knee[1] - 2.2f * s, 6.8f * s, 4.4f * s, 1.4f * s, metal);
            r.sdf.roundedRect(knee[0] - 3.4f * s, knee[1] - 2.2f * s, 6.8f * s, 1.3f * s, 0.8f * s,
                    ObservatoryPalette.alpha(metalLight, 0.8f));
            r.sdf.circle(knee[0] + (rear ? 0 : (i == 0 ? -4.2f : 4.2f)) * s, knee[1], 1.4f * s, brass);
            // Rubber foot.
            r.sdf.roundedRect(foot[0] - 3.8f * s, foot[1] - 1.4f * s, 7.6f * s, 2.8f * s, 1.3f * s, 0xFF0A0A12);
        }
        float[] a = lerp(pivotX, headY, feet[0][0], feet[0][1], 0.42f);
        float[] b = lerp(pivotX, headY, feet[1][0], feet[1][1], 0.42f);
        float[] c = lerp(pivotX, headY, feet[2][0], feet[2][1], 0.42f);
        r.sdf.roundLine(a[0], a[1], c[0], c[1], 1.4f * s, metal);
        r.sdf.roundLine(c[0], c[1], b[0], b[1], 1.4f * s, metal);
        float trayY = (a[1] + b[1]) / 2;
        r.sdf.roundedRect(a[0] - 1 * s, trayY - 1.6f * s, b[0] - a[0] + 2 * s, 3.2f * s, 1.4f * s, metalLight);
        for (int i = 0; i < 3; i++) {
            float ex = a[0] + (b[0] - a[0]) * (0.28f + i * 0.22f);
            r.sdf.roundedRect(ex - 2 * s, trayY - 5.2f * s, 4 * s, 4 * s, 1 * s, ObservatoryPalette.shade(chrome, 0.55f));
            r.sdf.roundedRect(ex - 2 * s, trayY - 5.2f * s, 4 * s, 1.1f * s, 0.5f * s, i == 1 ? brass : chrome);
        }

        // Hand-controller cable hanging from the mount.
        float cableX0 = pivotX + 7 * s, cableY0 = pivotY + 14 * s;
        float sway = (float) Math.sin(time * 0.6f) * 1.2f * s;
        float prevX = cableX0, prevY = cableY0;
        for (int i = 1; i <= 10; i++) {
            float t = i / 10f;
            float cx = cableX0 + t * 14 * s + (float) Math.sin(t * Math.PI) * sway;
            float cy = cableY0 + t * 34 * s + (float) Math.sin(t * Math.PI) * 9 * s;
            r.sdf.roundLine(prevX, prevY, cx, cy, 0.8f * s, 0xFF0B0B14);
            prevX = cx;
            prevY = cy;
        }
        r.sdf.roundedRect(prevX - 3 * s, prevY, 6 * s, 10 * s, 1.6f * s, metal);
        r.sdf.roundedRect(prevX - 2 * s, prevY + 1.5f * s, 4 * s, 3 * s, 0.8f * s,
                ObservatoryPalette.alpha(PALETTE.accent, 0.55f + 0.2f * (float) Math.sin(time * 2.1f)));

        // Counterweight shaft and weight.
        float cwX = pivotX - 23 * s, cwY = pivotY + 29 * s;
        r.sdf.roundLine(pivotX, pivotY, cwX, cwY, 2.2f * s, chrome);
        r.sdf.roundLine(pivotX - 0.5f * s, pivotY - 0.5f * s, cwX - 0.5f * s, cwY - 0.5f * s, 0.6f * s, ObservatoryPalette.alpha(WHITE, 0.5f));
        r.sdf.circle(cwX, cwY, 7 * s, metal);
        r.sdf.circle(cwX - 1.6f * s, cwY - 1.6f * s, 4.6f * s, ObservatoryPalette.alpha(paintLight, 0.45f));
        r.sdf.circle(cwX - 2.6f * s, cwY - 2.6f * s, 1.6f * s, ObservatoryPalette.alpha(WHITE, 0.35f));
        r.sdf.border(cwX - 7 * s, cwY - 7 * s, 14 * s, 14 * s, 7 * s, 0.6f * s, ObservatoryPalette.alpha(PALETTE.accent, 0.4f));
        r.sdf.circle(cwX - 4.6f * s, cwY - 4.6f * s, 0.9f * s, brass);

        // Equatorial mount: housing, motor box with a status LED, and setting circles.
        r.sdf.roundedRect(pivotX - 10 * s, pivotY + 1 * s, 20 * s, 18 * s, 3.5f * s, metal);
        r.sdf.gradientRoundedRect(pivotX - 10 * s, pivotY + 1 * s, 20 * s, 18 * s, 3.5f * s,
                ObservatoryPalette.alpha(paintLight, 0.55f), ObservatoryPalette.alpha(paintLight, 0.05f),
                0x00000000, ObservatoryPalette.alpha(paintLight, 0.25f));
        r.sdf.roundedRect(pivotX + 3 * s, pivotY + 8 * s, 9 * s, 9 * s, 1.6f * s, 0xFF0E0F1C);
        boolean ledOn = (time * 1.25f) % 1f < 0.12f || time == 0;
        int led = ledOn ? 0xFF4ADE80 : 0xFF1F5E3A;
        r.sdf.circle(pivotX + 7.5f * s, pivotY + 11 * s, 1.1f * s, led);
        if (ledOn) r.sdf.shadow(pivotX + 6.5f * s, pivotY + 10 * s, 2 * s, 2 * s, 1 * s, 2.5f * s, 0xAA4ADE80);
        float dial = 8.5f * s;
        r.sdf.circle(pivotX, pivotY, dial, chrome);
        r.sdf.circle(pivotX, pivotY, dial - 1.3f * s, metal);
        for (int i = 0; i < 24; i++) {
            float t = i / 24f * (float) Math.PI * 2 + time * 0.05f;
            float inner = dial - (i % 6 == 0 ? 3.2f : 2.2f) * s, outer = dial - 1.4f * s;
            r.sdf.roundLine(pivotX + (float) Math.cos(t) * inner, pivotY + (float) Math.sin(t) * inner,
                    pivotX + (float) Math.cos(t) * outer, pivotY + (float) Math.sin(t) * outer, 0.35f * s,
                    ObservatoryPalette.alpha(i % 6 == 0 ? brass : WHITE, 0.7f));
        }
        r.sdf.circle(pivotX, pivotY, 3.2f * s, metalLight);
        r.sdf.circle(pivotX - 0.8f * s, pivotY - 0.8f * s, 1.2f * s, ObservatoryPalette.alpha(WHITE, 0.55f));

        Matrix3x2fStack pose = r.graphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(pivotX, pivotY);
            pose.rotate(angle);
            // Dovetail and tube rings with clamp knobs.
            r.sdf.roundedRect(-34 * s, 9.5f * s, 68 * s, 4.5f * s, 1.2f * s, chrome);
            r.sdf.roundedRect(-34 * s, 12.2f * s, 68 * s, 1.8f * s, 0.8f * s, 0x66000000);

            // Rear: focuser drawtube, knobs, star diagonal and eyepiece.
            metalTube(r, -88 * s, 28 * s, 5 * s, metal, chrome, 0);
            for (float kx : new float[]{-82, -70}) {
                r.sdf.roundedRect(kx * s, 5.5f * s, 4.5f * s, 6.5f * s, 1.4f * s, metal);
                r.sdf.roundedRect(kx * s, 5.5f * s, 4.5f * s, 2 * s, 1 * s, chrome);
                for (int k = 0; k < 3; k++) {
                    r.sdf.rect((kx + 0.8f + k * 1.3f) * s, 8.4f * s, 0.4f * s, 3 * s, ObservatoryPalette.alpha(WHITE, 0.25f));
                }
            }
            // Star diagonal pointing up toward the observer.
            r.sdf.roundedRect(-97 * s, -6 * s, 11 * s, 12 * s, 2.4f * s, metal);
            r.sdf.roundedRect(-97 * s, -6 * s, 11 * s, 3 * s, 1.4f * s, ObservatoryPalette.alpha(chrome, 0.7f));
            pose.pushMatrix();
            try {
                pose.translate(-92 * s, -6 * s);
                pose.rotate(-57 * DEG);
                metalTube(r, 0, 16 * s, 3.6f * s, metal, chrome, 0);
                r.sdf.roundedRect(15 * s, -4.4f * s, 5 * s, 8.8f * s, 1.6f * s, 0xFF0B0B14);
                r.sdf.roundedRect(12 * s, -3.8f * s, 1.4f * s, 7.6f * s, 0.6f * s, brass);
            } finally {
                pose.popMatrix();
            }

            // Main optical tube.
            metalTube(r, -62 * s, 180 * s, 9.8f * s, paint, paintLight, 0);
            // Engraved model name along the tube.
            float label = 5.2f * s;
            r.text.draw("SATURN  102 ED", -10 * s, -label / 2 - 0.4f * s, label, ObservatoryPalette.alpha(PALETTE.accent, 0.55f));
            r.sdf.roundedRect(-12 * s, 4.6f * s, 62 * s, 0.5f * s, 0.25f * s, ObservatoryPalette.alpha(brass, 0.55f));
            // Tube rings.
            for (float ringX : new float[]{-38, 30}) {
                metalTube(r, ringX * s, 6 * s, 11.2f * s, ObservatoryPalette.shade(chrome, 0.55f), chrome, 0);
                r.sdf.roundedRect((ringX + 1.5f) * s, -15.5f * s, 3 * s, 4.5f * s, 1 * s, metal);
                r.sdf.roundedRect((ringX + 1.5f) * s, -15.5f * s, 3 * s, 1.3f * s, 0.6f * s, brass);
            }
            // Brass accent bands.
            for (float bandX : new float[]{-60, 96}) {
                r.sdf.roundedRect(bandX * s, -10.2f * s, 2.4f * s, 20.4f * s, 0.8f * s, ObservatoryPalette.shade(brass, 0.8f));
                r.sdf.roundedRect(bandX * s, -10.2f * s, 2.4f * s, 4.5f * s, 0.8f * s, brass);
            }
            // Finder scope on its bracket.
            r.sdf.roundedRect(24 * s, -15 * s, 3 * s, 6 * s, 1 * s, metal);
            r.sdf.roundedRect(50 * s, -15 * s, 3 * s, 6 * s, 1 * s, metal);
            metalTube(r, 12 * s, 54 * s, 3.4f * s, paint, paintLight, -18.5f * s);
            r.sdf.roundedRect(64 * s, -22.6f * s, 4 * s, 8.2f * s, 1.4f * s, chrome);
            r.sdf.circle(66.5f * s, -18.5f * s, 2.3f * s, ObservatoryPalette.mix(PALETTE.skyTop, PALETTE.nebulaB, 0.45f));
            r.sdf.circle(65.8f * s, -19.3f * s, 0.8f * s, ObservatoryPalette.alpha(WHITE, 0.7f));

            // Dew shield and lens cell.
            metalTube(r, 112 * s, 46 * s, 12.2f * s, paint, paintLight, 0);
            r.sdf.roundedRect(112 * s, -12.2f * s, 3 * s, 24.4f * s, 1 * s, ObservatoryPalette.alpha(0xFF000000, 0.35f));
            r.sdf.roundedRect(155 * s, -12.8f * s, 5 * s, 25.6f * s, 1.6f * s, chrome);
            r.sdf.roundedRect(155 * s, -12.8f * s, 5 * s, 6 * s, 1.6f * s, ObservatoryPalette.alpha(WHITE, 0.55f));

            // Objective lens, seen at an angle.
            pose.pushMatrix();
            try {
                pose.translate(lensLocal, 0);
                pose.scale(0.38f, 1);
                lens(r, s, time);
            } finally {
                pose.popMatrix();
            }
        } finally {
            pose.popMatrix();
        }

        // Lens flare in screen space so its rays stay straight.
        float sweep = glarePosition(time);
        float boost = (float) Math.exp(-sweep * sweep * 12);
        float pulse = 0.55f + 0.25f * (float) Math.sin(time * 1.7f) + 0.45f * boost;
        int flare = ObservatoryPalette.mix(PALETTE.nebulaB, WHITE, 0.5f);
        blob(r, lensX, lensY, 30 * s, 30 * s, ObservatoryPalette.alpha(PALETTE.nebulaB, 0.24f * pulse));
        r.sdf.roundLine(lensX - 34 * s * pulse, lensY, lensX + 34 * s * pulse, lensY, 0.7f * s,
                ObservatoryPalette.alpha(flare, 0.42f * pulse));
        r.sdf.roundLine(lensX, lensY - 15 * s * pulse, lensX, lensY + 15 * s * pulse, 0.6f * s,
                ObservatoryPalette.alpha(flare, 0.34f * pulse));
        // Diagonal rays.
        float diag = 9 * s * pulse;
        r.sdf.roundLine(lensX - diag, lensY - diag, lensX + diag, lensY + diag, 0.4f * s, ObservatoryPalette.alpha(flare, 0.18f * pulse));
        r.sdf.roundLine(lensX - diag, lensY + diag, lensX + diag, lensY - diag, 0.4f * s, ObservatoryPalette.alpha(flare, 0.18f * pulse));
        // Ghost reflections along the flare axis.
        for (int i = 1; i <= 3; i++) {
            float gx = lensX - dirX * i * 22 * s * (0.6f + boost), gy = lensY - dirY * i * 22 * s * (0.6f + boost);
            r.sdf.circle(gx, gy, (3.2f - i * 0.7f) * s, ObservatoryPalette.alpha(i == 2 ? PALETTE.nebulaA : PALETTE.nebulaB, 0.10f * pulse));
        }
        r.sdf.circle(lensX - 3 * s, lensY - 4 * s, 1.5f * s, ObservatoryPalette.alpha(WHITE, 0.8f * pulse));
    }


    /**
     * A metal tube along +x with smooth cylindrical shading: an anti-aliased SDF
     * silhouette, filled with many thin strips lit from above, a sharp specular
     * streak, and the nebula's glow reflected on the underside.
     */
    private static void metalTube(Renderer2D r, float x, float length, float half, int base, int light, float centerY) {
        float y = centerY - half;
        float corner = Math.min(2.5f, half * 0.3f);
        r.sdf.roundedRect(x, y, length, half * 2, corner, ObservatoryPalette.shade(base, 0.8f));
        int strips = 18;
        float inset = Math.min(0.6f, length * 0.02f);
        QuadBatch batch = new QuadBatch(strips);
        int reflect = ObservatoryPalette.mix(PALETTE.accent, PALETTE.nebulaA, 0.3f);
        int[] colors = new int[strips + 1];
        for (int i = 0; i <= strips; i++) {
            float v = -1 + 2f * i / strips;               // -1 top .. 1 bottom
            float nz = (float) Math.sqrt(Math.max(0, 1 - v * v));
            float lit = Math.clamp(0.18f + 0.62f * nz * (0.65f - 0.45f * v), 0, 1);
            int color = ObservatoryPalette.mix(ObservatoryPalette.shade(base, 0.55f), light, lit);
            float spec = (float) Math.exp(-Math.pow((v + 0.52f) / 0.09f, 2));
            color = ObservatoryPalette.mix(color, WHITE, spec * 0.55f);
            float under = FrameClock.smoothStep(Math.clamp((v - 0.55f) / 0.4f, 0, 1)) * nz;
            color = ObservatoryPalette.mix(color, reflect, under * 0.45f);
            float edge = 1 - nz;
            colors[i] = ObservatoryPalette.alpha(color, 1 - edge * edge * 0.6f);
        }
        for (int i = 0; i < strips; i++) {
            float y0 = y + half * 2 * i / strips, y1 = y + half * 2 * (i + 1) / strips;
            batch.add(x + inset, y0, colors[i], x + inset, y1, colors[i + 1],
                    x + length - inset, y1, colors[i + 1], x + length - inset, y0, colors[i]);
        }
        batch.flush(r);
    }

    /** Position of the glare sweep across the lens: -1..1 while visible, outside otherwise. */
    private static float glarePosition(float time) {
        float cycle = time * 0.34f % 1.7f;
        return cycle * 2 - 1.2f;
    }

    private static void lens(Renderer2D r, float s, float time) {
        float cell = 12 * s, glass = 10 * s;
        r.sdf.circle(0, 0, cell, ObservatoryPalette.mix(0xFF4A4F6E, PALETTE.accent, 0.12f));
        r.sdf.circle(0, 0, cell - 1.2f * s, 0xFF06070F);
        r.sdf.circle(0, 0, glass, ObservatoryPalette.mix(PALETTE.skyTop, PALETTE.nebulaC, 0.45f));
        r.sdf.circle(-1.2f * s, -1.4f * s, glass * 0.78f, ObservatoryPalette.alpha(ObservatoryPalette.mix(PALETTE.nebulaC, PALETTE.nebulaB, 0.4f), 0.6f));
        r.sdf.circle(-2.6f * s, -3 * s, glass * 0.42f, ObservatoryPalette.alpha(PALETTE.nebulaB, 0.42f));
        r.sdf.circle(2.4f * s, 3.2f * s, glass * 0.30f, ObservatoryPalette.alpha(PALETTE.nebulaA, 0.35f));
        r.sdf.circle(-3.2f * s, -4.2f * s, 2.1f * s, ObservatoryPalette.alpha(WHITE, 0.6f));
        r.sdf.border(-glass, -glass, glass * 2, glass * 2, glass, 0.55f * s, ObservatoryPalette.alpha(WHITE, 0.28f));
        // Multi-coating reflections: faint green / violet rings that drift.
        float drift = (float) Math.sin(time * 0.4f) * 0.8f * s;
        r.sdf.border(-glass * 0.72f + drift, -glass * 0.72f, glass * 1.44f, glass * 1.44f, glass * 0.72f, 0.5f * s,
                ObservatoryPalette.alpha(0xFF6EE7B7, 0.30f));
        r.sdf.border(-glass * 0.48f - drift, -glass * 0.48f, glass * 0.96f, glass * 0.96f, glass * 0.48f, 0.45f * s,
                ObservatoryPalette.alpha(PALETTE.nebulaA, 0.40f));

        float sweep = glarePosition(time);
        if (Math.abs(sweep) < 0.98f) {
            float x = sweep * glass;
            float chord = (float) Math.sqrt(Math.max(0, glass * glass - x * x)) * 0.82f;
            float strength = (1 - Math.abs(sweep)) * 0.7f;
            r.sdf.roundLine(x - chord * 0.25f, -chord, x + chord * 0.25f, chord, 2.6f * s,
                    ObservatoryPalette.alpha(WHITE, 0.22f * strength));
            r.sdf.roundLine(x - chord * 0.25f, -chord * 0.9f, x + chord * 0.25f, chord * 0.9f, 1.0f * s,
                    ObservatoryPalette.alpha(WHITE, 0.55f * strength));
        }
    }

    private static float[] lerp(float x0, float y0, float x1, float y1, float t) {
        return new float[]{x0 + (x1 - x0) * t, y0 + (y1 - y0) * t};
    }

    // ------------------------------------------------------------------ podium + player

    private static void drawPodium(Renderer2D r, CinematicMenuModule module, float width, float height, float su,
                                   float time, int mouseX, int mouseY, float delta, float groundY) {
        float cx = width * 0.835f - parallaxX * width * 0.008f;
        float baseY = groundY;
        float rx = 46 * su, k = 0.27f;
        float lowerH = 8 * su, upperH = 15 * su;
        float lowerRx = rx * 1.18f;
        float upperBottom = baseY - lowerH;
        float top = upperBottom - upperH;
        float pulse = 0.75f + 0.25f * (float) Math.sin(time * 1.6f);
        int body = ObservatoryPalette.mix(0xFF0E0D1C, PALETTE.nebulaC, 0.16f);
        int bodyEdge = ObservatoryPalette.shade(body, 0.55f);
        int glow = PALETTE.accent;

        // Light column behind the player.
        float beamTop = top - 210 * su;
        quad(r, cx - rx * 0.35f, beamTop, glow & 0xFFFFFF, cx - rx * 0.95f, top, ObservatoryPalette.alpha(glow, 0.15f),
                cx + rx * 0.95f, top, ObservatoryPalette.alpha(glow, 0.15f), cx + rx * 0.35f, beamTop, glow & 0xFFFFFF);
        blob(r, cx, top - 6 * su, rx * 3.2f, rx * 1.1f, ObservatoryPalette.alpha(glow, 0.22f * pulse));
        r.sdf.shadow(cx - lowerRx, baseY - 2 * su, lowerRx * 2, 5 * su, 2 * su, 6 * su, 0xAA000000);

        // Lower tier.
        ellipse(r, cx, baseY, lowerRx, k, bodyEdge);
        sideGradient(r, cx, lowerRx, upperBottom, lowerH, body, bodyEdge);
        ellipse(r, cx, upperBottom, lowerRx, k, ObservatoryPalette.mix(body, glow, 0.08f));
        ellipseBorder(r, cx, upperBottom, lowerRx, k, 0.8f, ObservatoryPalette.alpha(glow, 0.55f));

        // Upper tier.
        sideGradient(r, cx, rx, top, upperH, body, bodyEdge);
        r.fill(cx - rx, top + upperH * 0.55f, rx * 2, Math.max(r.pixelSize(), 0.9f * su),
                ObservatoryPalette.alpha(glow, 0.85f * pulse), false);
        blob(r, cx, top + upperH * 0.58f, rx * 2.2f, 6 * su, ObservatoryPalette.alpha(glow, 0.30f * pulse));
        ellipse(r, cx, top, rx, k, ObservatoryPalette.mix(body, glow, 0.14f));
        ellipse(r, cx, top, rx * 0.78f, k, ObservatoryPalette.mix(body, glow, 0.22f));
        ellipseBorder(r, cx, top, rx * 0.93f, k, 1.2f, ObservatoryPalette.alpha(glow, 0.95f * pulse));
        ellipseBorder(r, cx, top, rx * 0.6f, k, 0.7f, ObservatoryPalette.alpha(glow, 0.40f));
        ellipseBorder(r, cx, top, rx, k, 0.8f, ObservatoryPalette.alpha(WHITE, 0.25f));
        if (!module.lowMotion()) {
            // Energy ripples spreading out from the pad.
            for (int wave = 0; wave < 3; wave++) {
                float phase = (time * 0.28f + wave / 3f) % 1f;
                float fade = (1 - phase) * (1 - phase) * FrameClock.smoothStep(Math.clamp(phase / 0.12f, 0, 1));
                ellipseBorder(r, cx, top, rx * (0.7f + phase * 0.95f), k, 0.5f + 0.9f * (1 - phase),
                        ObservatoryPalette.alpha(ObservatoryPalette.mix(glow, WHITE, 0.2f), 0.5f * fade));
            }
        }

        // Holographic orbit ring: the back half is drawn before the player.
        float orbitR = rx * 1.12f, orbitY = top - 10 * su;
        orbit(r, cx, orbitY, orbitR, k, true, time);

        // Player.
        float scale = 4.6f * su;
        float headY = top - 28 * scale;
        float lookTargetX = Math.clamp((mouseX - cx) / (width * 0.45f), -1, 1);
        float lookTargetY = Math.clamp((mouseY - headY) / (height * 0.5f), -1, 1);
        float follow = 1 - (float) Math.exp(-delta * 4);
        lookX += (lookTargetX - lookX) * follow;
        lookY += (lookTargetY - lookY) * follow;
        float spin = 0;
        float spinT = (elapsed - spinStart) / 2.2f;
        if (spinT >= 0 && spinT < 1) spin = 360 * FrameClock.smoothStep(spinT);
        r.sdf.shadow(cx - 10 * scale * 0.5f, top - 1.2f * su, 10 * scale, 2.4f * su, 1.2f * su, 3 * su, 0x99000000);
        if (module.skinPreview()) {
            Identifier cape = null;
            try {
                CapeModule capeModule = SaturnClient.MODULES.get(CapeModule.class);
                if (capeModule.isEnabled()) cape = capeModule.previewTexture();
            } catch (RuntimeException ignored) {
                cape = null;
            }
            float bodyYaw = -22 + (module.lowMotion() ? 0 : (float) Math.sin(time * 0.32f) * 8) + spin + lookX * 6;
            var playerPose = new ObservatoryPlayerModel.Pose(bodyYaw, Math.clamp(lookX * 24, -22, 22),
                    Math.clamp(lookY * 14, -5, 12),
                    module.lowMotion() ? 0 : elapsed, module.lowMotion() ? 0 : 1);
            ObservatoryPlayerModel.render(r, cx, top + 0.4f * su, scale, playerPose, cape, glow);
            modelLeft = cx - 9 * scale;
            modelRight = cx + 9 * scale;
            modelTop = top - 33 * scale;
            modelBottom = top;
        } else {
            modelLeft = modelRight = modelTop = modelBottom = -1;
        }

        orbit(r, cx, orbitY, orbitR, k, false, time);

        // Rising motes.
        for (int i = 0; i < 16; i++) {
            float speed = 0.10f + hash(i + 900) * 0.12f;
            float progress = (time * speed + hash(i + 910)) % 1f;
            float px = cx + (hash(i + 920) - 0.5f) * rx * 1.7f + (float) Math.sin(time * 0.8f + i) * 3 * su;
            float py = top - progress * 150 * su;
            float alpha = (float) Math.sin(Math.PI * progress) * 0.75f;
            r.sdf.circle(px, py, (0.55f + hash(i + 930) * 0.7f) * Math.max(0.8f, su),
                    ObservatoryPalette.alpha(ObservatoryPalette.mix(glow, WHITE, 0.4f), alpha));
        }

        if (module.skinPreview()) nameTag(r, cx, top - 32.5f * scale - 6 * su, su);
    }

    private static void nameTag(Renderer2D r, float cx, float bottom, float su) {
        String name = Minecraft.getInstance().getUser().getName();
        float size = 8.5f * Math.max(0.85f, su);
        float textW = r.text.measure(name, size).width();
        float h = size + 8;
        float w = textW + 22;
        float x = cx - w / 2, y = bottom - h;
        r.sdf.shadow(x, y, w, h, h / 2, 6, 0x66000000);
        r.blur.liquidGlass(r, x, y, w, h, h / 2, GLASS | 0xFF000000, 0, 0.45f, 0.5f);
        r.sdf.border(x, y, w, h, h / 2, 0.75f, ObservatoryPalette.alpha(PALETTE.accent, 0.45f));
        r.sdf.circle(x + 8, y + h / 2, 2.2f, 0xFF4ADE80);
        r.sdf.shadow(x + 7, y + h / 2 - 1, 2, 2, 1, 2.2f, 0x884ADE80);
        r.text.draw(name, x + 14, r.text.topInBox(y, h, size), size, TEXT);
    }

    private static void ellipse(Renderer2D r, float cx, float cy, float radius, float k, int color) {
        Matrix3x2fStack pose = r.graphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(cx, cy);
            pose.scale(1, k);
            r.sdf.circle(0, 0, radius, color);
        } finally {
            pose.popMatrix();
        }
    }

    private static void ellipseBorder(Renderer2D r, float cx, float cy, float radius, float k, float thickness, int color) {
        float feather = r.pixelSize();
        int segments = 96;
        QuadBatch batch = new QuadBatch(segments * 3);
        for (int i = 0; i < segments; i++) {
            float t0 = (float) (Math.PI * 2 * i / segments), t1 = (float) (Math.PI * 2 * (i + 1) / segments);
            ellipseStrip(batch, cx, cy, radius, k, t0, t1, thickness, feather, color, color);
        }
        batch.flush(r);
    }

    /** One segment of an anti-aliased elliptical line. */
    private static void ellipseStrip(QuadBatch batch, float cx, float cy, float radius, float k, float t0, float t1,
                                     float thickness, float feather, int c0, int c1) {
        float[] p0 = ellipse(radius, k, t0), p1 = ellipse(radius, k, t1);
        float[] n0 = ellipseNormal(k, t0), n1 = ellipseNormal(k, t1);
        float half = thickness / 2;
        float ax = cx + p0[0], ay = cy + p0[1], bx = cx + p1[0], by = cy + p1[1];
        int clear0 = c0 & 0xFFFFFF, clear1 = c1 & 0xFFFFFF;
        batch.add(ax - n0[0] * half, ay - n0[1] * half, c0, bx - n1[0] * half, by - n1[1] * half, c1,
                bx + n1[0] * half, by + n1[1] * half, c1, ax + n0[0] * half, ay + n0[1] * half, c0);
        batch.add(ax - n0[0] * (half + feather), ay - n0[1] * (half + feather), clear0,
                bx - n1[0] * (half + feather), by - n1[1] * (half + feather), clear1,
                bx - n1[0] * half, by - n1[1] * half, c1, ax - n0[0] * half, ay - n0[1] * half, c0);
        batch.add(ax + n0[0] * half, ay + n0[1] * half, c0, bx + n1[0] * half, by + n1[1] * half, c1,
                bx + n1[0] * (half + feather), by + n1[1] * (half + feather), clear1,
                ax + n0[0] * (half + feather), ay + n0[1] * (half + feather), clear0);
    }

    private static void orbit(Renderer2D r, float cx, float cy, float radius, float k, boolean back, float time) {
        int segments = 64;
        float feather = r.pixelSize();
        QuadBatch batch = new QuadBatch(segments * 3);
        for (int i = 0; i < segments; i++) {
            float t0 = (back ? (float) Math.PI : 0) + (float) Math.PI * i / segments;
            float t1 = (back ? (float) Math.PI : 0) + (float) Math.PI * (i + 1) / segments;
            float dash0 = 0.5f + 0.5f * (float) Math.sin(t0 * 10 - time * 1.6f);
            float dash1 = 0.5f + 0.5f * (float) Math.sin(t1 * 10 - time * 1.6f);
            float depth = back ? 0.45f : 1f;
            int c0 = ObservatoryPalette.alpha(PALETTE.accent, (0.18f + 0.55f * dash0 * dash0) * depth);
            int c1 = ObservatoryPalette.alpha(PALETTE.accent, (0.18f + 0.55f * dash1 * dash1) * depth);
            ellipseStrip(batch, cx, cy, radius, k, t0, t1, 0.8f, feather, c0, c1);
        }
        batch.flush(r);
    }

    private static void sideGradient(Renderer2D r, float cx, float radius, float y, float h, int mid, int edge) {
        float half = radius;
        r.gradient(cx - half, y, half, h, edge, edge, mid, mid, false);
        r.gradient(cx, y, half, h, mid, mid, edge, edge, false);
    }

    // ------------------------------------------------------------------ UI

    private static void drawHeader(Renderer2D r, CinematicMenuModule module, float width, float height, float ui, float intro) {
        if (STACK.isEmpty()) return;
        float top = STACK.getFirst().y - 70 * ui + (1 - intro) * 8 * ui;
        float titleSize = 25 * ui;
        String title = "SATURN CLIENT";
        TextRenderer heading = r.text.withFont(TextRenderer.Font.HITMARKER);
        float titleW = heading.measure(title, titleSize).width();
        float markSize = 26 * ui;
        float gap = 9 * ui;
        float total = markSize + gap + titleW;
        float x = (width - total) / 2;
        float titleY = top + 8 * ui;

        r.sdf.shadow(x, titleY, total, titleSize, titleSize / 2, 16 * ui, ObservatoryPalette.alpha(PALETTE.accent, 0.20f));
        float breathe = 0.5f + 0.5f * (float) Math.sin(elapsed * 1.3f);
        r.sdf.shadow(x + markSize * 0.15f, titleY + (titleSize - markSize) / 2 + markSize * 0.15f,
                markSize * 0.7f, markSize * 0.7f, markSize * 0.35f, (6 + 5 * breathe) * ui,
                ObservatoryPalette.alpha(PALETTE.accent, 0.25f + 0.25f * breathe));
        r.textures.image(MARK, x, titleY + (titleSize - markSize) / 2 - 1 * ui, markSize, markSize, WHITE);
        float markCx = x + markSize / 2, markCy = titleY + (titleSize - markSize) / 2 - 1 * ui + markSize / 2;
        r.sdf.border(markCx - markSize * 0.68f, markCy - markSize * 0.68f, markSize * 1.36f, markSize * 1.36f,
                markSize * 0.68f, 0.6f * ui, ObservatoryPalette.alpha(PALETTE.accent, 0.22f + 0.14f * breathe));
        float textX = x + markSize + gap;
        int from = TEXT;
        int to = ObservatoryPalette.mix(PALETTE.accent, WHITE, 0.25f);
        // A slow light sweep glides across the wordmark every few seconds.
        float cycle = (elapsed % 6.5f) / 6.5f;
        float sweepX = textX - titleW * 0.3f + cycle * titleW * 2.2f;
        float sweepW = titleW * 0.09f;
        heading.drawColored(title, textX, heading.topInBox(titleY, titleSize, titleSize), titleSize, (px, py) -> {
            int base = ObservatoryPalette.mix(from, to, Math.clamp((px - textX) / Math.max(1, titleW), 0, 1) * 0.85f);
            float d = (px - sweepX - (py - titleY) * 0.35f) / sweepW;
            return ObservatoryPalette.mix(base, WHITE, (float) Math.exp(-d * d) * 0.85f);
        });

        String subtitle = "OBSERVATORY  \u00b7  " + module.skyTheme().toUpperCase(Locale.ROOT);
        float subSize = 7.2f * ui;
        float subW = semibold(r).measure(subtitle, subSize).width();
        float subY = titleY + titleSize + 7 * ui;
        float pillW = subW + 16 * ui, pillH = subSize + 6 * ui;
        float pillX = width / 2 - pillW / 2, pillY = subY - 3 * ui;
        r.sdf.roundedRect(pillX, pillY, pillW, pillH, pillH / 2, ObservatoryPalette.alpha(GLASS, 0.45f));
        r.sdf.border(pillX, pillY, pillW, pillH, pillH / 2, 0.6f, ObservatoryPalette.alpha(PALETTE.accent, 0.30f));
        semibold(r).centered(subtitle, width / 2, r.text.topInBox(pillY, pillH, subSize), subSize,
                ObservatoryPalette.mix(MUTED, WHITE, 0.35f));
        float lineW = 28 * ui;
        float lineY = pillY + pillH * 0.5f;
        int accent = PALETTE.accent;
        r.gradient(pillX - 8 * ui - lineW, lineY, lineW, Math.max(r.pixelSize(), 0.6f),
                accent & 0xFFFFFF, accent & 0xFFFFFF, ObservatoryPalette.alpha(accent, 0.75f), ObservatoryPalette.alpha(accent, 0.75f), false);
        r.gradient(pillX + pillW + 8 * ui, lineY, lineW, Math.max(r.pixelSize(), 0.6f),
                ObservatoryPalette.alpha(accent, 0.75f), ObservatoryPalette.alpha(accent, 0.75f), accent & 0xFFFFFF, accent & 0xFFFFFF, false);
    }

    private static float splitWidth(Slot slot) {
        return slot.h;
    }

    private static boolean overDropdown(double mx, double my) {
        return DROPDOWN.value() > 0.05f && mx >= dropX && mx <= dropX + dropW && my >= dropY && my <= dropY + dropH;
    }

    private static void drawStack(Renderer2D r, CinematicMenuModule module, float ui, int mouseX, int mouseY,
                                  float delta, float intro) {
        for (int i = 0; i < STACK.size(); i++) {
            Slot slot = STACK.get(i);
            // Each button glides in from the left, one after another.
            float enter = stagger(0.22f + i * 0.08f, 0.65f);
            if (enter <= 0.002f) continue;
            try (var fade = r.pushOpacity(Math.min(1, enter * 1.4f))) {
                drawStackButton(r, module, slot, ui, mouseX, mouseY, delta, enter);
            }
        }
    }

    private static void drawStackButton(Renderer2D r, CinematicMenuModule module, Slot slot, float ui,
                                        int mouseX, int mouseY, float delta, float enter) {
        {
            boolean enabled = slot.active();
            boolean hovered = enabled && slot.inside(mouseX, mouseY) && !overDropdown(mouseX, mouseY);
            boolean focused = slot.widget != null && slot.widget.isFocused();
            SpringAnimation spring = slot.widget != null
                    ? WIDGET_HOVERS.computeIfAbsent(slot.widget, ignored -> new SpringAnimation())
                    : HOVERS.computeIfAbsent(slot.kind, ignored -> new SpringAnimation());
            float hover = Math.clamp(spring.update(hovered || focused ? 1 : 0, 16, 1, delta), 0, 1);
            float x = slot.x - (1 - easeOutBack(enter)) * 22 * ui, y = slot.y, w = slot.w, h = slot.h;
            float radius = 9 * ui;
            boolean primary = !STACK.isEmpty() && STACK.getFirst() == slot;
            glassButton(r, module, x, y, w, h, radius, hover, ui, primary);
            if (hover > 0.01f) {
                // A soft light that follows the cursor across the glass.
                float spot = Math.clamp(mouseX, x + h * 0.6f, x + w - h * 0.6f);
                r.sdf.shadow(spot - h * 0.35f, y + h * 0.2f, h * 0.7f, h * 0.6f, h * 0.3f, h * 0.45f,
                        ObservatoryPalette.alpha(ObservatoryPalette.mix(PALETTE.accent, WHITE, 0.3f), 0.14f * hover));
            }

            // Icon sits in its own tinted tile, like a launcher shortcut.
            float tile = h - 12 * ui;
            float tileX = x + 6 * ui, tileY = y + (h - tile) / 2;
            int tileTint = primary ? ObservatoryPalette.mix(PALETTE.accent, PALETTE.nebulaA, 0.35f) : PALETTE.accent;
            r.sdf.gradientRoundedRect(tileX, tileY, tile, tile, 6 * ui,
                    ObservatoryPalette.alpha(tileTint, 0.26f + 0.18f * hover), ObservatoryPalette.alpha(tileTint, 0.10f + 0.10f * hover),
                    ObservatoryPalette.alpha(tileTint, 0.10f + 0.10f * hover), ObservatoryPalette.alpha(tileTint, 0.26f + 0.18f * hover));
            r.sdf.border(tileX, tileY, tile, tile, 6 * ui, 0.6f, ObservatoryPalette.alpha(tileTint, 0.30f + 0.35f * hover));
            Kind iconKind = slot.kind == Kind.STACK && slot.label.toLowerCase(java.util.Locale.ROOT).contains("friend")
                    ? Kind.MULTIPLAYER : slot.kind;
            int iconColor = enabled ? ObservatoryPalette.mix(0xFFE4E6FA, WHITE, hover) : 0x66C9CCE6;
            icon(r, iconKind, tileX + tile / 2, tileY + tile / 2, 8.5f * ui, iconColor);

            float labelSize = LABEL_SIZE * ui;
            int labelColor = enabled ? WHITE : 0x73F3F1FF;
            TextRenderer label = semibold(r);
            float labelX = x + LABEL_OFFSET * ui + hover * 2 * ui;
            float labelY = label.topInBox(y, h, labelSize);
            label.draw(slot.label, labelX, labelY + 0.6f * ui, labelSize, 0x40000000);
            label.draw(slot.label, labelX, labelY, labelSize, labelColor);

            String description = description(slot.kind);
            if (slot.kind != Kind.LAST_PLAYED && description != null && hover < 0.99f) {
                float size = 7 * ui;
                float descW = r.text.measure(description, size).width();
                float room = x + w - 12 * ui - (labelX + label.measure(slot.label, labelSize).width() + 10 * ui);
                if (descW <= room) {
                    r.text.draw(description, x + w - 12 * ui - descW - hover * 6 * ui, r.text.topInBox(y, h, size), size,
                            ObservatoryPalette.alpha(0xFFE2E4F8, 0.78f * (1 - hover)));
                }
            }

            if (slot.kind == Kind.LAST_PLAYED) {
                drawLastPlayedExtras(r, slot, x, y, w, h, ui, mouseX, mouseY, delta);
            } else if (hover > 0.01f) {
                float cx = x + w - 14 * ui + (1 - hover) * -4 * ui;
                chevron(r, cx, y + h / 2, 3.2f * ui, ObservatoryPalette.alpha(PALETTE.accent, hover), false);
            }
        }
    }

    private static void drawLastPlayedExtras(Renderer2D r, Slot slot, float x, float y, float w, float h, float ui,
                                             int mouseX, int mouseY, float delta) {
        float split = splitWidth(slot);
        boolean any = recent != null && !recent.isEmpty();
        String detail = any ? recent.getFirst().name() : "No servers yet";
        float detailSize = 7.5f * ui;
        float labelEnd = x + LABEL_OFFSET * ui + semibold(r).measure(slot.label, LABEL_SIZE * ui).width() + 10 * ui;
        float detailRight = x + w - split - 8 * ui;
        float room = Math.max(0, detailRight - labelEnd);
        if (!any && r.text.measure(detail, detailSize).width() > room) detail = "None yet";
        String clipped = clip(r, detail, detailSize, room);
        // A two-letter stub with an ellipsis reads as a glitch: show all of it or nothing.
        if (!clipped.equals(detail) && clipped.replace("...", "").replace("\u2026", "").length() < 6) clipped = "";
        if (!clipped.isEmpty()) {
            float detailW = r.text.measure(clipped, detailSize).width();
            r.text.draw(clipped, detailRight - detailW, r.text.topInBox(y, h, detailSize), detailSize, 0xC7E2E4F8);
        }
        boolean splitHovered = any && slot.inside(mouseX, mouseY) && mouseX >= x + w - split;
        float splitHover = Math.clamp(SPLIT_HOVER.update(splitHovered || dropdownOpen ? 1 : 0, 16, 1, delta), 0, 1);
        r.fill(x + w - split, y + h * 0.24f, Math.max(r.pixelSize(), 0.6f), h * 0.52f,
                ObservatoryPalette.alpha(WHITE, 0.14f), false);
        if (splitHover > 0.01f) {
            r.sdf.roundedRect(x + w - split + 3 * ui, y + 3 * ui, split - 6 * ui, h - 6 * ui, 5 * ui,
                    ObservatoryPalette.alpha(PALETTE.accent, 0.14f * splitHover));
        }
        int color = any ? ObservatoryPalette.mix(0xFFC9CCE6, PALETTE.accent, splitHover) : 0x55C9CCE6;
        chevron(r, x + w - split / 2, y + h / 2, 3.2f * ui, color, !dropdownOpen);
    }

    private static void drawDropdown(Renderer2D r, CinematicMenuModule module, float ui, int mouseX, int mouseY,
                                     float delta) {
        Slot last = stackSlot(Kind.LAST_PLAYED);
        float open = Math.clamp(DROPDOWN.update(dropdownOpen ? 1 : 0, 18, 1, delta), 0, 1);
        if (last == null || recent == null || recent.isEmpty() || open < 0.01f) {
            dropH = 0;
            return;
        }
        rowH = 23 * ui;
        float pad = 4 * ui;
        dropPad = pad;
        dropW = last.w;
        dropX = last.x;
        dropY = last.y + last.h + 4 * ui;
        dropH = pad * 2 + rowH * recent.size();
        float y = dropY - (1 - open) * 6 * ui;
        try (var fade = r.pushOpacity(open)) {
            float radius = 7 * ui;
            r.sdf.shadow(dropX, y, dropW, dropH, radius, 12 * ui, 0x99000000);
            r.blur.liquidGlass(r, dropX, y, dropW, dropH, radius, GLASS | 0xFF000000, 0, 0.62f, 0.4f);
            r.sdf.border(dropX, y, dropW, dropH, radius, 0.75f, ObservatoryPalette.alpha(PALETTE.accent, 0.40f));
            for (int i = 0; i < recent.size(); i++) {
                RecentServers.Entry entry = recent.get(i);
                float rowY = y + pad + i * rowH;
                boolean hovered = dropdownOpen && mouseX >= dropX && mouseX <= dropX + dropW
                        && mouseY >= dropY + pad + i * rowH && mouseY < dropY + pad + (i + 1) * rowH;
                float hover = Math.clamp(ROW_HOVERS[Math.min(i, ROW_HOVERS.length - 1)].update(hovered ? 1 : 0, 18, 1, delta), 0, 1);
                if (hover > 0.01f) {
                    r.sdf.roundedRect(dropX + pad, rowY, dropW - pad * 2, rowH, 5 * ui,
                            ObservatoryPalette.alpha(PALETTE.accent, 0.13f * hover));
                }
                float nameSize = 8.5f * ui, addressSize = 6.8f * ui;
                float textX = dropX + 22 * ui;
                r.sdf.circle(dropX + 13 * ui, rowY + rowH / 2, 2.2f * ui,
                        i == 0 ? 0xFF4ADE80 : ObservatoryPalette.alpha(PALETTE.accent, 0.8f));
                float maxText = dropW - 22 * ui - 36 * ui;
                r.text.draw(clip(r, entry.name(), nameSize, maxText), textX, rowY + rowH * 0.5f - nameSize - 0.5f * ui + 2.2f * ui,
                        nameSize, TEXT);
                r.text.draw(clip(r, RecentServers.displayAddress(entry.address()), addressSize, maxText), textX,
                        rowY + rowH * 0.5f + 1.6f * ui, addressSize, MUTED);
                String join = "JOIN";
                float joinSize = 7 * ui;
                float joinW = r.text.measure(join, joinSize).width();
                r.text.draw(join, dropX + dropW - pad - 8 * ui - joinW, r.text.topInBox(rowY, rowH, joinSize), joinSize,
                        ObservatoryPalette.alpha(PALETTE.accent, 0.35f + 0.65f * hover));
            }
        }
    }

    private static final float LABEL_SIZE = 9.5f;
    private static final float LABEL_OFFSET = 31;

    private static TextRenderer semibold(Renderer2D r) {
        return r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
    }

    private static String description(Kind kind) {
        return switch (kind) {
            case SINGLEPLAYER -> "Your worlds";
            case MULTIPLAYER -> "Servers & LAN";
            case REALMS -> "Cloud worlds";
            default -> null;
        };
    }

    /**
     * Liquid glass: a clear slab that bends the scene through its bevelled rim,
     * with a specular edge catching the light. The primary action is tinted with
     * the theme accent; hovering thickens the glass and lights it up.
     */
    private static void glassButton(Renderer2D r, CinematicMenuModule module, float x, float y, float w, float h,
                                    float radius, float hover, float ui, boolean primary) {
        float glow = module.hoverGlow() / 100f;
        r.sdf.shadow(x, y + 4 * ui, w, h, radius, 10 * ui, 0x66000000);
        if (hover > 0.01f || primary) {
            float strength = Math.max(hover, primary ? 0.45f : 0);
            r.sdf.shadow(x, y, w, h, radius, (8 + module.hoverBloom() * 0.4f) * ui,
                    ObservatoryPalette.alpha(PALETTE.accent, 0.38f * strength * glow));
        }
        int tintColor = primary ? ObservatoryPalette.mix(PALETTE.accent, PALETTE.nebulaA, 0.40f)
                : ObservatoryPalette.mix(PALETTE.nebulaC, PALETTE.accent, 0.35f * hover);
        float tintStrength = primary ? 0.26f + 0.08f * hover : 0.08f + 0.10f * hover;
        r.blur.liquidGlass(r, x, y, w, h, radius, tintColor | 0xFF000000, hover, tintStrength, 0.55f);
        float innerR = Math.max(1f, radius - 1.2f * ui);
        r.sdf.roundedRect(x + 1.5f * ui, y + 1 * ui, w - 3 * ui, Math.min(h * 0.38f, 8 * ui), innerR,
                ObservatoryPalette.alpha(WHITE, 0.08f + 0.05f * hover));
        if (hover > 0.02f || primary) {
            float bounce = primary ? Math.max(0.45f, hover) : hover;
            r.sdf.roundedRect(x + 3 * ui, y + h - 3.6f * ui, w - 6 * ui, 2.4f * ui, 1.2f * ui,
                    ObservatoryPalette.alpha(PALETTE.accent, 0.14f * bounce));
        }
        r.sdf.border(x + 0.85f, y + 0.85f, w - 1.7f, h - 1.7f, Math.max(1f, radius - 0.85f), 0.55f,
                ObservatoryPalette.alpha(WHITE, 0.12f + 0.10f * hover));
        int top = ObservatoryPalette.mix(ObservatoryPalette.alpha(WHITE, 0.45f), ObservatoryPalette.alpha(PALETTE.accent, 1f), hover * 0.7f);
        int bottom = ObservatoryPalette.mix(ObservatoryPalette.alpha(WHITE, 0.10f), ObservatoryPalette.alpha(PALETTE.accent, 0.45f), hover);
        r.sdf.gradientBorder(x, y, w, h, radius, 0.6f, top, bottom, bottom, ObservatoryPalette.alpha(WHITE, 0.25f));
        if (primary || hover > 0.04f) {
            float barStrength = primary ? Math.max(0.55f, hover) : hover;
            float barH = h * (0.42f + 0.16f * barStrength);
            r.sdf.roundedRect(x + 1.8f * ui, y + (h - barH) / 2, 1.8f * ui, barH, 0.9f * ui,
                    ObservatoryPalette.alpha(PALETTE.accent, 0.85f * barStrength));
        }
    }

    private static void drawDock(Renderer2D r, CinematicMenuModule module, float ui, int mouseX, int mouseY,
                                 float delta, float intro) {
        if (DOCK.isEmpty()) return;
        float slide = (1 - intro) * 14 * ui;
        Slot first = DOCK.getFirst(), last = DOCK.getLast();
        float pad = 6 * ui;
        float x = first.x - pad, y = first.y - pad + slide;
        float w = last.x + last.w + pad - x, h = first.h + pad * 2;
        r.sdf.shadow(x, y, w, h, h / 2, 14 * ui, 0x80000000);
        r.blur.liquidGlass(r, x, y, w, h, h / 2, PALETTE.skyTop | 0xFF000000, 0, 0.35f, 0.35f);
        r.sdf.roundedRect(x + 6 * ui, y + 1.1f * ui, w - 12 * ui, Math.min(h * 0.35f, 7 * ui), h / 2,
                ObservatoryPalette.alpha(WHITE, 0.07f));
        r.sdf.border(x + 0.85f, y + 0.85f, w - 1.7f, h - 1.7f, h / 2 - 0.85f, 0.5f,
                ObservatoryPalette.alpha(WHITE, 0.11f));
        r.sdf.gradientBorder(x, y, w, h, h / 2, 0.6f, ObservatoryPalette.alpha(WHITE, 0.38f),
                ObservatoryPalette.alpha(WHITE, 0.08f), ObservatoryPalette.alpha(WHITE, 0.08f), ObservatoryPalette.alpha(WHITE, 0.22f));

        Slot tooltip = null;
        float tooltipHover = 0;
        for (Slot slot : DOCK) {
            if (slot.separatorBefore) {
                float sx = slot.x - 10 * ui;
                r.fill(sx, slot.y + slide + slot.h * 0.2f, Math.max(r.pixelSize(), 0.6f), slot.h * 0.6f,
                        ObservatoryPalette.alpha(WHITE, 0.14f), false);
            }
            boolean hovered = slot.active() && slot.insideCircle(mouseX, mouseY - slide) && !overDropdown(mouseX, mouseY);
            boolean focused = slot.widget != null && slot.widget.isFocused();
            SpringAnimation spring = slot.widget != null
                    ? WIDGET_HOVERS.computeIfAbsent(slot.widget, ignored -> new SpringAnimation())
                    : HOVERS.computeIfAbsent(slot.kind, ignored -> new SpringAnimation());
            float hover = Math.clamp(spring.update(hovered || focused ? 1 : 0, 18, 1, delta), 0, 1);
            if (hover > tooltipHover) {
                tooltipHover = hover;
                tooltip = slot;
            }
            int index = DOCK.indexOf(slot);
            float pop = easeOutBack(stagger(0.55f + index * 0.045f, 0.5f));
            if (pop <= 0.002f) continue;
            float bob = (float) Math.sin(elapsed * 1.6f + index * 0.7f) * 0.35f * ui * (1 - hover);
            float cx = slot.x + slot.w / 2, cy = slot.y + slot.h / 2 + slide - hover * 1.5f * ui + bob;
            float radius = slot.w / 2 * (1 + 0.06f * hover) * Math.max(0.01f, pop);
            int accent = slot.kind == Kind.QUIT ? DANGER : PALETTE.accent;
            if (hover > 0.01f) {
                r.sdf.shadow(cx - radius, cy - radius, radius * 2, radius * 2, radius, 6 * ui,
                        ObservatoryPalette.alpha(accent, 0.45f * hover * module.hoverGlow() / 100f));
            }
            float d = radius * 2;
            r.blur.liquidGlass(r, cx - radius, cy - radius, d, d, radius,
                    ObservatoryPalette.mix(PALETTE.nebulaC, accent, 0.5f) | 0xFF000000, hover, 0.10f + 0.22f * hover, 0.7f);
            int rimTop = ObservatoryPalette.mix(ObservatoryPalette.alpha(WHITE, 0.30f), ObservatoryPalette.alpha(accent, 1f), hover);
            int rimBottom = ObservatoryPalette.mix(ObservatoryPalette.alpha(WHITE, 0.06f), ObservatoryPalette.alpha(accent, 0.45f), hover);
            r.sdf.gradientBorder(cx - radius, cy - radius, d, d, radius, 0.75f + 0.2f * hover, rimTop, rimBottom, rimBottom, rimTop);
            int iconColor = slot.active() ? ObservatoryPalette.mix(0xFFD3D6EE, WHITE, hover) : 0x66D3D6EE;
            icon(r, slot.kind, cx, cy, 10 * ui, iconColor);
        }

        if (tooltip != null && tooltipHover > 0.02f) {
            String label = tooltip.label;
            float size = 7.5f * ui;
            float tw = semibold(r).measure(label, size).width();
            float th = size + 8 * ui;
            float tx = tooltip.x + tooltip.w / 2 - (tw + 14 * ui) / 2;
            float ty = y - th - 6 * ui + (1 - tooltipHover) * 3 * ui;
            try (var fade = r.pushOpacity(tooltipHover)) {
                r.blur.liquidGlass(r, tx, ty, tw + 14 * ui, th, th / 2, GLASS | 0xFF000000, 0, 0.55f, 0.5f);
                r.sdf.border(tx, ty, tw + 14 * ui, th, th / 2, 0.75f, ObservatoryPalette.alpha(PALETTE.accent, 0.5f));
                semibold(r).draw(label, tx + 7 * ui, r.text.topInBox(ty, th, size), size, TEXT);
            }
        }
    }

    private static void drawAccountChip(Renderer2D r, CinematicMenuModule module, float width, float ui,
                                        int mouseX, int mouseY, float delta) {
        String name = Minecraft.getInstance().getUser().getName();
        String greeting = greeting();
        float nameSize = 8.5f * ui, greetSize = 6.5f * ui;
        float h = 26 * ui;
        float textW = Math.max(semibold(r).measure(name, nameSize).width(), r.text.measure(greeting, greetSize).width());
        float x = 12 * ui, y = 12 * ui;
        float w = h + 4 * ui + textW + 14 * ui;
        accountX = x; accountY = y; accountW = w; accountH = h;
        boolean accHovered = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
        float accHover = Math.clamp(ACCOUNT_HOVER.update(accHovered ? 1 : 0, 18, 1, delta), 0, 1);

        r.blur.liquidGlass(r, x, y, w, h, h / 2, PALETTE.skyTop | 0xFF000000, accHover * 0.6f, 0.30f + 0.08f * accHover, 0.5f);
        r.sdf.roundedRect(x + 6 * ui, y + 1 * ui, w - 12 * ui, 5 * ui, h / 2, ObservatoryPalette.alpha(WHITE, 0.07f));
        r.sdf.gradientBorder(x, y, w, h, h / 2, 0.6f,
                ObservatoryPalette.mix(ObservatoryPalette.alpha(WHITE, 0.40f), ObservatoryPalette.alpha(PALETTE.accent, 0.9f), accHover),
                ObservatoryPalette.alpha(WHITE, 0.08f), ObservatoryPalette.alpha(WHITE, 0.08f), ObservatoryPalette.alpha(WHITE, 0.22f));
        float face = h - 9 * ui;
        float fx = x + 4.5f * ui, fy = y + 4.5f * ui;
        r.sdf.roundedRect(fx - 0.8f * ui, fy - 0.8f * ui, face + 1.6f * ui, face + 1.6f * ui, 2.5f * ui,
                ObservatoryPalette.alpha(PALETTE.accent, 0.6f + 0.3f * accHover));
        ObservatoryPlayerModel.face(r, fx, fy, face);
        float tx = x + h + 2 * ui;
        r.text.draw(greeting, tx, y + 5 * ui, greetSize, MUTED);
        semibold(r).draw(name, tx, y + 5 * ui + greetSize + 3 * ui, nameSize, WHITE);

        String themeLabel = module.skyTheme();
        float pillSize = 7.6f * ui;
        float pillTextW = semibold(r).measure(themeLabel, pillSize).width();
        float px = x + w + 8 * ui;
        float pw = 24 * ui + pillTextW + 12 * ui;
        if (px + pw < width - 160 * ui) {
            themePillX = px; themePillY = y; themePillW = pw; themePillH = h;
            boolean pillHovered = mouseX >= px && mouseX <= px + pw && mouseY >= y && mouseY <= y + h;
            float pillHover = Math.clamp(THEME_PILL_HOVER.update(pillHovered ? 1 : 0, 18, 1, delta), 0, 1);
            r.blur.liquidGlass(r, px, y, pw, h, h / 2, PALETTE.nebulaC | 0xFF000000, pillHover * 0.7f, 0.22f + 0.14f * pillHover, 0.5f);
            r.sdf.roundedRect(px + 6 * ui, y + 1 * ui, pw - 12 * ui, 5 * ui, h / 2, ObservatoryPalette.alpha(WHITE, 0.07f));
            r.sdf.gradientBorder(px, y, pw, h, h / 2, 0.6f,
                    ObservatoryPalette.mix(ObservatoryPalette.alpha(WHITE, 0.35f), ObservatoryPalette.alpha(PALETTE.accent, 1f), pillHover),
                    ObservatoryPalette.alpha(WHITE, 0.08f), ObservatoryPalette.alpha(WHITE, 0.08f), ObservatoryPalette.alpha(WHITE, 0.20f));
            float dotY = y + h / 2;
            r.sdf.circle(px + 10 * ui, dotY, 2.3f * ui, PALETTE.nebulaA);
            r.sdf.circle(px + 14.5f * ui, dotY, 2.3f * ui, PALETTE.nebulaB);
            r.sdf.circle(px + 19 * ui, dotY, 2.3f * ui, PALETTE.accent);
            semibold(r).draw(themeLabel, px + 26 * ui, r.text.topInBox(y, h, pillSize), pillSize,
                    ObservatoryPalette.mix(MUTED, WHITE, 0.55f + 0.45f * pillHover));
        } else {
            themePillX = themePillY = themePillW = themePillH = -1;
        }
    }

    private static void drawFooter(Renderer2D r, float width, float height, float ui, int mouseX, int mouseY) {
        float size = 7 * ui;
        String left = "Saturn Client " + version() + "   Minecraft " + minecraftVersion();
        if (dev.saturnclient.utils.network.UpdateChecker.available()) {
            left += "   •   UPDATE AVAILABLE: " + dev.saturnclient.utils.network.UpdateChecker.latestTag();
        }
        float leftW = r.text.measure(left, size).width();
        Slot first = DOCK.isEmpty() ? null : DOCK.getFirst();
        float dockLeft = first == null ? width : first.x - 6 * ui;
        if (12 * ui + leftW < dockLeft - 8 * ui) {
            r.text.draw(left, 12 * ui, height - 12 * ui - size - 2, size, ObservatoryPalette.alpha(MUTED, 0.8f));
        }
        if (credits != null) {
            String text = "Copyright Mojang AB. Do not distribute!";
            float textW = r.text.measure(text, size).width();
            float cx = width - 12 * ui - textW;
            float cy = height - 12 * ui - size - 2;
            if (cx < dockRight + 8 * ui) {
                // Not enough room beside the dock: the notice moves to the upper right corner.
                cy = 12 * ui;
            }
            place(credits, cx, cy, textW, size + 2);
            boolean hovered = credits.inside(mouseX, mouseY);
            int color = hovered ? TEXT : ObservatoryPalette.alpha(MUTED, 0.8f);
            r.text.draw(text, credits.x, credits.y + 1, size, color);
            if (hovered) r.fill(credits.x, credits.y + size + 2.2f, credits.w, Math.max(r.pixelSize(), 0.5f), color, false);
        }
    }

    private static void drawToast(Renderer2D r, float width, float ui) {
        float age = elapsed - toastTime;
        if (age < 0 || age > 2.2f || toast.isEmpty()) return;
        float alpha = Math.min(FrameClock.smoothStep(Math.clamp(age / 0.18f, 0, 1)),
                1 - FrameClock.smoothStep(Math.clamp((age - 1.7f) / 0.5f, 0, 1)));
        float size = 8 * ui;
        float tw = r.text.measure(toast, size).width();
        float h = size + 10 * ui, w = tw + 22 * ui;
        float x = (width - w) / 2, y = 12 * ui + (1 - alpha) * -6 * ui;
        try (var fade = r.pushOpacity(alpha)) {
            r.blur.liquidGlass(r, x, y, w, h, h / 2, GLASS | 0xFF000000, 0, 0.55f, 0.5f);
            r.sdf.border(x, y, w, h, h / 2, 0.8f, ObservatoryPalette.alpha(PALETTE.accent, 0.65f));
            r.text.draw(toast, x + 11 * ui, r.text.topInBox(y, h, size), size, TEXT);
        }
    }

    // ------------------------------------------------------------------ vector icons

    private static void icon(Renderer2D r, Kind kind, float cx, float cy, float size, int color) {
        float s = size / 10f;
        float line = Math.max(0.8f, 1.15f * s);
        switch (kind) {
            case SINGLEPLAYER -> {
                r.sdf.circle(cx, cy - 2.4f * s, 2.3f * s, color);
                r.sdf.roundedRect(cx - 3.8f * s, cy + 1.2f * s, 7.6f * s, 3.8f * s, 1.9f * s, color);
            }
            case MULTIPLAYER -> {
                int back = ObservatoryPalette.alpha(color, ((color >>> 24) / 255f) * 0.6f);
                r.sdf.circle(cx + 2.6f * s, cy - 2.8f * s, 1.9f * s, back);
                r.sdf.roundedRect(cx + 0.4f * s, cy + 0.4f * s, 5.2f * s, 3.4f * s, 1.7f * s, back);
                r.sdf.circle(cx - 1.4f * s, cy - 2.0f * s, 2.2f * s, color);
                r.sdf.roundedRect(cx - 5 * s, cy + 1.4f * s, 7.2f * s, 3.6f * s, 1.8f * s, color);
            }
            case LAST_PLAYED -> {
                r.sdf.border(cx - 4.6f * s, cy - 4.6f * s, 9.2f * s, 9.2f * s, 4.6f * s, line, color);
                r.sdf.roundLine(cx, cy - 2.4f * s, cx, cy, line, color);
                r.sdf.roundLine(cx, cy, cx + 1.9f * s, cy + 1.3f * s, line, color);
            }
            case REALMS -> {
                r.sdf.circle(cx - 2.2f * s, cy + 0.6f * s, 2.4f * s, color);
                r.sdf.circle(cx + 0.6f * s, cy - 1.0f * s, 3.0f * s, color);
                r.sdf.circle(cx + 3.0f * s, cy + 1.0f * s, 2.0f * s, color);
                r.sdf.roundedRect(cx - 4.6f * s, cy + 0.8f * s, 9.6f * s, 2.4f * s, 1.2f * s, color);
            }
            case MOD_MENU -> {
                float c = 1.7f * s, g = 0.8f * s, q = 3.4f * s;
                r.sdf.roundedRect(cx - g / 2 - q, cy - g / 2 - q, q, q, c * 0.6f, color);
                r.sdf.roundedRect(cx + g / 2, cy - g / 2 - q, q, q, c * 0.6f, color);
                r.sdf.roundedRect(cx - g / 2 - q, cy + g / 2, q, q, c * 0.6f, color);
                r.sdf.border(cx + g / 2, cy + g / 2, q, q, c * 0.6f, line * 0.8f, color);
            }
            case MODS -> {
                r.sdf.roundedRect(cx - 4 * s, cy - 2.6f * s, 6.8f * s, 6.8f * s, 1.4f * s, color);
                r.sdf.circle(cx - 0.6f * s, cy - 3.6f * s, 1.5f * s, color);
                r.sdf.circle(cx + 3.6f * s, cy + 0.8f * s, 1.5f * s, color);
            }
            case COSMETICS -> {
                sparkle(r, cx - 1 * s, cy + 0.6f * s, 4.4f * s, line, color);
                sparkle(r, cx + 3.4f * s, cy - 3.2f * s, 2.0f * s, line * 0.8f, color);
            }
            case HUD_EDITOR -> {
                r.sdf.border(cx - 4.8f * s, cy - 3.8f * s, 9.6f * s, 7.6f * s, 1.6f * s, line, color);
                r.sdf.roundedRect(cx - 3.1f * s, cy - 2.1f * s, 2.8f * s, 1.6f * s, 0.6f * s, color);
                r.sdf.roundedRect(cx + 0.6f * s, cy + 0.6f * s, 2.6f * s, 1.6f * s, 0.6f * s, color);
            }
            case THEMES -> {
                r.sdf.border(cx - 4.7f * s, cy - 4.7f * s, 9.4f * s, 9.4f * s, 4.7f * s, line, color);
                float alpha = (color >>> 24) / 255f;
                r.sdf.circle(cx - 1.8f * s, cy - 1.4f * s, 1.25f * s, ObservatoryPalette.alpha(PALETTE.nebulaA, alpha));
                r.sdf.circle(cx + 1.6f * s, cy - 1.6f * s, 1.25f * s, ObservatoryPalette.alpha(PALETTE.nebulaB, alpha));
                r.sdf.circle(cx + 0.2f * s, cy + 1.9f * s, 1.25f * s, ObservatoryPalette.alpha(PALETTE.accent, alpha));
            }
            case SETTINGS -> {
                for (int i = 0; i < 8; i++) {
                    float a = i * (float) Math.PI / 4;
                    float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
                    r.sdf.roundLine(cx + ca * 3.4f * s, cy + sa * 3.4f * s, cx + ca * 4.6f * s, cy + sa * 4.6f * s,
                            1.7f * s, color);
                }
                r.sdf.border(cx - 3.5f * s, cy - 3.5f * s, 7 * s, 7 * s, 3.5f * s, 1.6f * s, color);
                r.sdf.border(cx - 1.4f * s, cy - 1.4f * s, 2.8f * s, 2.8f * s, 1.4f * s, line * 0.8f, color);
            }
            case LANGUAGE -> {
                r.sdf.border(cx - 4.7f * s, cy - 4.7f * s, 9.4f * s, 9.4f * s, 4.7f * s, line, color);
                Matrix3x2fStack pose = r.graphics().pose();
                pose.pushMatrix();
                try {
                    pose.translate(cx, cy);
                    pose.scale(0.45f, 1);
                    r.sdf.border(-4.7f * s, -4.7f * s, 9.4f * s, 9.4f * s, 4.7f * s, line * 1.6f, color);
                } finally {
                    pose.popMatrix();
                }
                r.sdf.roundLine(cx - 4.4f * s, cy, cx + 4.4f * s, cy, line * 0.85f, color);
            }
            case ACCESSIBILITY -> {
                r.sdf.border(cx - 4.7f * s, cy - 4.7f * s, 9.4f * s, 9.4f * s, 4.7f * s, line, color);
                r.sdf.circle(cx, cy - 2.4f * s, 1.05f * s, color);
                r.sdf.roundLine(cx - 2.6f * s, cy - 0.7f * s, cx + 2.6f * s, cy - 0.7f * s, line * 0.85f, color);
                r.sdf.roundLine(cx, cy - 0.7f * s, cx, cy + 1.1f * s, line * 0.85f, color);
                r.sdf.roundLine(cx, cy + 1.1f * s, cx - 1.5f * s, cy + 3.1f * s, line * 0.85f, color);
                r.sdf.roundLine(cx, cy + 1.1f * s, cx + 1.5f * s, cy + 3.1f * s, line * 0.85f, color);
            }
            case QUIT -> {
                int segments = 14;
                float radius = 4.2f * s;
                float start = -55 * DEG, end = 235 * DEG;
                float px = 0, py = 0;
                for (int i = 0; i <= segments; i++) {
                    float a = start - (start - end) * i / segments;
                    float x = cx + (float) Math.cos(a) * radius, y = cy - (float) Math.sin(a) * radius;
                    if (i > 0) r.sdf.roundLine(px, py, x, y, line, color);
                    px = x;
                    py = y;
                }
                r.sdf.roundLine(cx, cy - 5.2f * s, cx, cy - 1.0f * s, line, color);
            }
            default -> r.sdf.circle(cx, cy, 2 * s, color);
        }
    }

    private static void sparkle(Renderer2D r, float cx, float cy, float size, float line, int color) {
        r.sdf.roundLine(cx - size, cy, cx + size, cy, line, color);
        r.sdf.roundLine(cx, cy - size, cx, cy + size, line, color);
        r.sdf.circle(cx, cy, size * 0.32f, color);
    }

    private static void chevron(Renderer2D r, float cx, float cy, float size, int color, boolean down) {
        float line = Math.max(0.8f, size * 0.34f);
        if (down) {
            r.sdf.roundLine(cx - size, cy - size * 0.45f, cx, cy + size * 0.5f, line, color);
            r.sdf.roundLine(cx, cy + size * 0.5f, cx + size, cy - size * 0.45f, line, color);
        } else {
            r.sdf.roundLine(cx - size * 0.45f, cy - size, cx + size * 0.5f, cy, line, color);
            r.sdf.roundLine(cx + size * 0.5f, cy, cx - size * 0.45f, cy + size, line, color);
        }
    }

    // ------------------------------------------------------------------ helpers

    private static String clip(Renderer2D r, String text, float size, float maxWidth) {
        if (r.text.measure(text, size).width() <= maxWidth) return text;
        String ellipsis = "\u2026";
        int end = text.length();
        while (end > 0 && r.text.measure(text.substring(0, end) + ellipsis, size).width() > maxWidth) end--;
        return end <= 0 ? "" : text.substring(0, end).stripTrailing() + ellipsis;
    }

    private static String greeting() {
        int hour = LocalTime.now().getHour();
        if (hour < 5) return "Good night";
        if (hour < 12) return "Good morning";
        if (hour < 18) return "Good afternoon";
        return "Good evening";
    }

    private static String version() {
        if (version == null) {
            version = FabricLoader.getInstance().getModContainer(SaturnClient.MOD_ID)
                    .map(container -> "v" + container.getMetadata().getVersion().getFriendlyString())
                    .orElse("");
        }
        return version;
    }

    private static String minecraftVersion() {
        return FabricLoader.getInstance().getModContainer("minecraft")
                .map(container -> container.getMetadata().getVersion().getFriendlyString())
                .orElse("");
    }

    private static float hash(int value) {
        float noise = (float) Math.sin((value + 1) * 12.9898) * 43758.5453f;
        return noise - (float) Math.floor(noise);
    }

    /** Single untextured quad with per-vertex colours (corners in drawing order). */
    private static void quad(Renderer2D r, float x0, float y0, int c0, float x1, float y1, int c1,
                             float x2, float y2, int c2, float x3, float y3, int c3) {
        QuadBatch batch = new QuadBatch(1);
        batch.add(x0, y0, c0, x1, y1, c1, x2, y2, c2, x3, y3, c3);
        batch.flush(r);
    }

    /** Collects many coloured quads into one GUI element. */
    private static final class QuadBatch {
        private float[] points;
        private int[] colors;
        private int quads;
        private float left = Float.MAX_VALUE, top = Float.MAX_VALUE, right = -Float.MAX_VALUE, bottom = -Float.MAX_VALUE;

        QuadBatch(int capacity) {
            points = new float[Math.max(1, capacity) * 8];
            colors = new int[Math.max(1, capacity) * 4];
        }

        void add(float x0, float y0, int c0, float x1, float y1, int c1,
                 float x2, float y2, int c2, float x3, float y3, int c3) {
            if (quads * 8 + 8 > points.length) {
                points = Arrays.copyOf(points, points.length * 2);
                colors = Arrays.copyOf(colors, colors.length * 2);
            }
            int p = quads * 8, c = quads * 4;
            points[p] = x0;
            points[p + 1] = y0;
            points[p + 2] = x1;
            points[p + 3] = y1;
            points[p + 4] = x2;
            points[p + 5] = y2;
            points[p + 6] = x3;
            points[p + 7] = y3;
            colors[c] = c0;
            colors[c + 1] = c1;
            colors[c + 2] = c2;
            colors[c + 3] = c3;
            for (int i = 0; i < 4; i++) {
                left = Math.min(left, points[p + i * 2]);
                right = Math.max(right, points[p + i * 2]);
                top = Math.min(top, points[p + i * 2 + 1]);
                bottom = Math.max(bottom, points[p + i * 2 + 1]);
            }
            quads++;
        }

        void flush(Renderer2D r) {
            if (quads == 0) return;
            float[] p = Arrays.copyOf(points, quads * 8);
            int[] c = Arrays.copyOf(colors, quads * 4);
            int count = quads;
            float width = Math.max(right - left, 0.01f), height = Math.max(bottom - top, 0.01f);
            r.submit(RenderPipelines.GUI, TextureSetup.noTexture(), left, top, width, height, (vertices, pose) -> {
                for (int i = 0; i < count * 4; i++) {
                    vertices.addVertexWith2DPose(pose, p[i * 2], p[i * 2 + 1]).setColor(c[i]);
                }
            });
            quads = 0;
            left = top = Float.MAX_VALUE;
            right = bottom = -Float.MAX_VALUE;
        }
    }
}
