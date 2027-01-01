package dev.saturnclient.renderer;

import com.mojang.blaze3d.platform.InputConstants;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.audio.SaturnSounds;
import dev.saturnclient.audio.UiSounds;
import dev.saturnclient.gui.screens.UiFx;
import dev.saturnclient.gui.screens.GambleScreen;
import dev.saturnclient.systems.modules.client.CinematicMenuModule;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.systems.modules.render.CapeModule;
import dev.saturnclient.systems.stars.BoardNotice;
import dev.saturnclient.systems.stars.StarGame;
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
 * "Observatory" title screen: Saturn over the surface of one of its moons, with the
 * player's real 3D skin, twinkling stars and shooting stars. The title, the buttons and
 * a dock of utility buttons form one column on the left.
 *
 * <p>Every vanilla title widget keeps its real action: it is only moved under
 * the button drawn for it, so keyboard navigation, narration, Essential and
 * Mod Menu keep working. Widgets this class does not recognise are left alone.
 */
public final class ObservatoryMenuRenderer {
    private enum Kind {
        SINGLEPLAYER("Singleplayer"), MULTIPLAYER("Multiplayer"), LAST_PLAYED("Last Played"),
        REALMS("Realms"), GAMBLE("Gamble"), STACK(""), MOD_MENU("Mod Menu"), MODS("Mods"), COSMETICS("Cosmetics"),
        HUD_EDITOR("HUD Editor"), THEMES("Themes"), SETTINGS("Settings"), LANGUAGE("Language"),
        ACCESSIBILITY("Accessibility"), QUIT("Quit Game"), CREDITS(""),
        /** Only a picture: for a button that another mod adds for friends. */
        FRIENDS("");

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
    private static float nextMeteor = 6;
    private static float frameDelta;
    private static boolean meteorPair;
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
    /** Space in front of an icon that starts a new group. */
    private static float dockGap;
    /** Right and top edge of the wordmark, so the corner chips can stay clear of it. */
    private static float headerRight, headerTop;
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
        StarGame.leave();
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
        nextMeteor = 4 + RANDOM.nextFloat() * 4;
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
        frameDelta = delta;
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
        classify(title);
        float ui = uiScale(width, height);
        layout(width, height, ui);

        try (Renderer2D renderer = new Renderer2D(graphics, TextRenderer.Font.INTER_MEDIUM)) {
            long look = skyKey(module, still);
            if (still) {
                // Nothing moves, so the whole scene is drawn once and kept.
                BackdropCache.SKY.draw(renderer, width, height, look, true, () -> {
                    drawSky(renderer, width, height);
                    drawNebula(renderer, width, height, time, module);
                    drawScene(renderer, module, width, height, su, time);
                });
            } else {
                BackdropCache.SKY.draw(renderer, width, height, look, false, () -> {
                    drawSky(renderer, width, height);
                    drawNebula(renderer, width, height, time, module);
                });
                drawScene(renderer, module, width, height, su, time);
            }
            drawThemeFeature(renderer, module, width, height, su, time);
            drawPlayer(renderer, module, width, height, su, time, mouseX, mouseY, delta);
            drawVignette(renderer, width, height);
            StarGame.drawStars(renderer, PALETTE, width, height, ui, delta, still);
            if (StarGame.menuOpacity() < 1) dropdownOpen = false;

            float intro = FrameClock.smoothStep(Math.clamp((elapsed - 0.08f) / 0.85f, 0, 1));
            try (var fade = renderer.pushOpacity(intro * StarGame.menuOpacity())) {
                drawHeader(renderer, module, width, height, ui, intro);
                drawStack(renderer, module, ui, mouseX, mouseY, delta, intro);
                drawDock(renderer, module, ui, mouseX, mouseY, delta, intro);
                drawAccountChip(renderer, module, width, ui, mouseX, mouseY, delta);
                drawFooter(renderer, width, height, ui, mouseX, mouseY);
                drawDropdown(renderer, module, ui, mouseX, mouseY, delta);
                drawToast(renderer, width, ui);
            }
            drawStarHud(renderer, module, width, ui, intro, mouseX, mouseY, still);
            hoverSound(mouseX, mouseY);
            UiFx.draw(renderer, height);
            float black = 1 - FrameClock.smoothStep(Math.clamp(elapsed / 0.6f, 0, 1));
            if (black > 0.004f) renderer.fill(0, 0, width, height, ObservatoryPalette.alpha(0xFF000000, black));
        }
    }

    /** Score of the shooting star game, in the gap between the dock and the player, or under the corner chips when a theme picture fills that gap. */
    private static void drawStarHud(Renderer2D r, CinematicMenuModule module, float width, float ui, float intro, int mouseX, int mouseY, boolean still) {
        if (DOCK.isEmpty()) return;
        Slot first = DOCK.getFirst(), last = DOCK.getLast();
        boolean corner = themeImage(module.skyTheme()) != null && themePillW > 0;
        float left = corner ? Math.min(themePillX, accountX + accountW - 150 * ui) : last.x + last.w + 22 * ui;
        float right = corner ? accountX + accountW : (modelLeft > 0 ? modelLeft : width) - 14 * ui;
        float top = corner ? themePillY + themePillH + 8 * ui : first.y - 5 * ui;
        try (var fade = r.pushOpacity(intro)) {
            StarGame.drawHud(r, PALETTE, left, right, top, first.h + 10 * ui, corner, mouseX, mouseY, still);
        }
        float noticeY = corner ? top + first.h + 43 * ui : accountY + accountH + 8 * ui;
        BoardNotice.draw(r, accountX + accountW, noticeY, ui, frameDelta, intro * StarGame.menuOpacity(), mouseX, mouseY);
    }

    private static String reached = "";
    private static int lastMouseX, lastMouseY;

    /** The same quiet tick as in the rest of Saturn when the mouse reaches a button. */
    private static void hoverSound(int mouseX, int mouseY) {
        if (mouseX == lastMouseX && mouseY == lastMouseY || StarGame.menuOpacity() < 1) return;
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        String now = "";
        for (Slot slot : STACK) if (slot.active() && slot.inside(mouseX, mouseY)) now = slot.label;
        for (Slot slot : DOCK) if (slot.active() && slot.inside(mouseX, mouseY)) now = slot.label;
        if (dropdownOpen && mouseX >= dropX && mouseX <= dropX + dropW && mouseY >= dropY && mouseY <= dropY + dropH) now = "row" + (int) ((mouseY - dropY - dropPad) / Math.max(1, rowH));
        else if (now.isEmpty() && overButton(mouseX, mouseY)) now = mouseX >= accountX ? "account" : "theme";
        if (!now.isEmpty() && !now.equals(reached)) UiSounds.play(SaturnSounds.HOVER);
        reached = now;
    }

    /** True over anything the menu itself reacts to. */
    private static boolean overButton(double mx, double my) {
        for (Slot slot : STACK) if (slot.inside(mx, my)) return true;
        for (Slot slot : DOCK) if (slot.inside(mx, my)) return true;
        return dropdownOpen && mx >= dropX && mx <= dropX + dropW && my >= dropY && my <= dropY + dropH
                || credits != null && credits.inside(mx, my)
                || mx >= themePillX && mx <= themePillX + themePillW && my >= themePillY && my <= themePillY + themePillH
                || mx >= accountX && mx <= accountX + accountW && my >= accountY && my <= accountY + accountH;
    }

    /** Everything between the clouds and the player. */
    private static void drawScene(Renderer2D r, CinematicMenuModule module, float width, float height, float su, float time) {
        if (module.aurora()) drawAurora(r, width, height, su, time);
        drawStars(r, module, width, height, time);
        if (module.constellations()) drawConstellations(r, width, height, time);
        if (module.shootingStars() && !module.lowMotion() && !StarGame.on()) drawMeteors(r, width, height, su, frameDelta);
        drawPlanet(r, width, height, time);
        drawSurface(r, width, height);
    }

    /** Changes whenever the remembered sky would look different. */
    private static long skyKey(CinematicMenuModule module, boolean still) {
        ObservatoryPalette p = PALETTE;
        long key = java.util.Arrays.hashCode(new int[] {p.skyTop, p.skyMid, p.skyLow, p.nebulaA, p.nebulaB, p.nebulaC,
                p.accent, p.planetLight, p.planetDark, p.ring, Math.round(parallaxX * 20000), Math.round(parallaxY * 20000),
                Math.round(module.starDensity())});
        return key * 8 + (still ? 1 : 0) + (module.aurora() ? 2 : 0) + (module.constellations() ? 4 : 0);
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
        // More buttons need a taller column, so a low window draws everything a little smaller.
        return Math.max(0.5f, Math.min(scale, (height - 16) / Math.max(280f, HEADER_H + STACK.size() * 33 + 49)));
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
        STACK.add(new Slot(Kind.GAMBLE, null, Kind.GAMBLE.label));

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
        // Title, buttons and dock share one column on the left; the scene keeps the rest.
        float columnW = 232 * ui, columnX = Math.max(14 * ui, width * 0.06f);
        float buttonH = 28 * ui, gap = 5 * ui, dockSize = 22 * ui, dockPad = 4 * ui, separator = 7 * ui, dockGapY = 10 * ui;
        float dockH = dockSize + dockPad * 2;
        float stackH = STACK.size() * (buttonH + gap) - gap;
        float total = HEADER_H * ui + stackH + dockGapY + dockH;
        float y = Math.max(8 * ui, (height - 14 * ui - total) / 2) + HEADER_H * ui;
        for (Slot slot : STACK) {
            place(slot, columnX, y, columnW, buttonH);
            y += buttonH + gap;
        }

        float separators = 0;
        for (Slot slot : DOCK) if (slot.separatorBefore) separators += separator;
        // The icons spread out so that the dock is exactly as wide as the buttons.
        float spread = (columnW - dockPad * 2 - separators - DOCK.size() * dockSize) / Math.max(1, DOCK.size() - 1);
        float x = columnX + dockPad;
        for (int i = 0; i < DOCK.size(); i++) {
            Slot slot = DOCK.get(i);
            if (i > 0) x += spread;
            if (slot.separatorBefore) x += separator;
            place(slot, x, y - gap + dockGapY + dockPad, dockSize, dockSize);
            x += dockSize;
        }
        dockGap = spread + separator;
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
        if (!active || screen == null || event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        double mx = event.x(), my = event.y();
        if (BoardNotice.clicked(mx, my) || StarGame.clicked(mx, my, overButton(mx, my))) return true;
        Minecraft minecraft = Minecraft.getInstance();
        Slot last = stackSlot(Kind.LAST_PLAYED);
        if (overButton(mx, my)) UiFx.tap(mx, my);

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

        Slot gamble = stackSlot(Kind.GAMBLE);
        if (gamble != null && gamble.inside(mx, my)) {
            click(minecraft);
            GambleScreen.open();
            return true;
        }

        // Minecraft's own buttons get the same click as ours.
        for (List<Slot> group : List.of(STACK, DOCK)) {
            for (Slot slot : group) {
                if (slot.widget == null || !slot.widget.active || !slot.inside(mx, my)) continue;
                click(minecraft);
                slot.widget.onClick(event, false);
                return true;
            }
        }

        for (Slot slot : DOCK) {
            if (slot.widget != null || !slot.inside(mx, my)) continue;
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
        UiSounds.play(SaturnSounds.CLICK);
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
        // Deep space: the clouds stay a backdrop, so Saturn and the buttons stand out.
        r.fill(0, 0, width, height, ObservatoryPalette.alpha(ObservatoryPalette.shade(PALETTE.skyTop, 0.8f), 0.60f), false);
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
            // One long shooting star every 10 to 30 seconds, now and then with a second right behind it.
            boolean pair = !meteorPair && RANDOM.nextFloat() < 0.25f;
            meteorPair = pair;
            nextMeteor = pair ? 0.35f + RANDOM.nextFloat() * 0.4f : 10 + RANDOM.nextFloat() * 20;
            for (Meteor meteor : METEORS) {
                if (meteor.active) continue;
                boolean leftward = RANDOM.nextFloat() < 0.7f;
                float angle = (16 + RANDOM.nextFloat() * 22) * DEG;
                meteor.dx = (float) Math.cos(angle) * (leftward ? -1 : 1);
                meteor.dy = (float) Math.sin(angle);
                meteor.x = width * (leftward ? 0.35f + RANDOM.nextFloat() * 0.7f : -0.05f + RANDOM.nextFloat() * 0.6f);
                meteor.y = height * (-0.04f + RANDOM.nextFloat() * 0.32f);
                meteor.speed = (360 + RANDOM.nextFloat() * 220) * Math.max(0.5f, su);
                meteor.max = 1.5f + RANDOM.nextFloat() * 0.7f;
                meteor.length = (190 + RANDOM.nextFloat() * 120) * Math.max(0.5f, su);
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
            float length = meteor.length * Math.min(1, meteor.life / 0.45f);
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

    /** Saturn, large on the right, with its rings, their shadows and two moons in one shader pass. */
    private static void drawPlanet(Renderer2D r, float width, float height, float time) {
        float radius = Math.min(height * 0.27f, width * 0.16f);
        float cx = width * 0.67f - parallaxX * width * 0.022f;
        float cy = height * 0.37f - parallaxY * height * 0.022f;
        float ex = 3.1f, ey = 1.45f;
        Matrix3x2fStack pose = r.graphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(cx, cy);
            pose.rotate(-16 * DEG);
            sceneShader(r, Pipelines.SATURN, -radius * ex, -radius * ey, radius * ex * 2, radius * ey * 2,
                    -ex, -ey, ex, ey, PALETTE.accent | 0xFF000000, PALETTE.planetLight, PALETTE.planetDark, time);
        } finally {
            pose.popMatrix();
        }
    }

    private static float[] ellipse(float radius, float flat, float angle) {
        return new float[]{(float) Math.cos(angle) * radius, (float) Math.sin(angle) * radius * flat};
    }

    // ------------------------------------------------------------------ ground

    /** The cratered moon the player stands on; it moves a little more than Saturn does. */
    private static void drawSurface(Renderer2D r, float width, float height) {
        float halfW = width / 2 / height, shift = parallaxX * 0.05f;
        float top = 0.72f;   // the highest peak stays below this part of the screen
        SceneShaders.quad(r, Pipelines.SATURN, 0, height * top, width, height * (1 - top), -halfW + shift, top - 0.5f, halfW + shift, 0.5f,
                PALETTE.accent | 0xFF000000, PALETTE.planetLight, PALETTE.planetDark, 0, true);
    }

    private static void drawVignette(Renderer2D r, float width, float height) {
        // Darker behind the column of buttons, open toward the scene.
        int shade = ObservatoryPalette.alpha(ObservatoryPalette.shade(PALETTE.skyTop, 0.5f), 0.72f), clear = shade & 0xFFFFFF;
        r.gradient(0, 0, width * 0.52f, height, shade, shade, clear, clear, false);
        r.gradient(0, height * 0.86f, width, height * 0.14f, 0x00000000, 0x80000000, 0x80000000, 0x00000000, false);
    }

    // ------------------------------------------------------------------ theme feature

    private static final Identifier NARUTO_ART = SaturnClient.id("textures/menu/naruto.png");
    private static final Identifier MIKU_ART = SaturnClient.id("textures/menu/miku.png");
    private static final Identifier ZORO_ART = SaturnClient.id("textures/menu/zoro.png");

    private static void drawThemeFeature(Renderer2D r, CinematicMenuModule module, float width, float height, float su, float time) {
        Identifier image = themeImage(module.skyTheme());
        if (image != null) drawThemeImage(r, image, width, height, su, time, 0.60f, 0.90f, 0.26f, 0.55f, -parallaxX * width * 0.01f);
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
            var tex = IconTexture.get(image);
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
            var tex = IconTexture.get(image);
            if (tex != null && tex.getTextureView() != null) {
                var setup = TextureSetup.singleTexture(tex.getTextureView(),
                        tex.getSampler());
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

    private static float smoother(float value) {
        float t = Math.clamp(value, 0, 1);
        return t * t * t * (t * (t * 6 - 15) + 10);
    }
    // ------------------------------------------------------------------ player

    /** The player's own skin, standing on the moon. */
    private static void drawPlayer(Renderer2D r, CinematicMenuModule module, float width, float height, float su,
                                   float time, int mouseX, int mouseY, float delta) {
        if (!module.skinPreview()) {
            modelLeft = modelRight = modelTop = modelBottom = -1;
            return;
        }
        float cx = width * 0.86f - parallaxX * width * 0.05f, feet = height * 0.915f, scale = 5 * su;
        float lookTargetX = Math.clamp((mouseX - cx) / (width * 0.45f), -1, 1);
        float lookTargetY = Math.clamp((mouseY - (feet - 28 * scale)) / (height * 0.5f), -1, 1);
        float follow = 1 - (float) Math.exp(-delta * 4);
        lookX += (lookTargetX - lookX) * follow;
        lookY += (lookTargetY - lookY) * follow;
        float spin = 0, spinT = (elapsed - spinStart) / 2.2f;
        if (spinT >= 0 && spinT < 1) spin = 360 * FrameClock.smoothStep(spinT);

        // Sunlight comes from the left, so the shadow falls to the right.
        r.sdf.shadow(cx - 4 * scale, feet - 0.8f * scale, 18 * scale, 1.6f * scale, 0.8f * scale, 1.3f * scale, 0xA6000004);
        r.sdf.shadow(cx - 5 * scale, feet - 0.6f * scale, 10 * scale, 1.2f * scale, 0.6f * scale, 0.7f * scale, 0xB3000004);
        Identifier cape = null;
        try {
            CapeModule capeModule = SaturnClient.MODULES.get(CapeModule.class);
            if (capeModule.isEnabled()) cape = capeModule.previewTexture();
        } catch (RuntimeException ignored) {
            // No cape to show.
        }
        boolean still = module.lowMotion();
        float bodyYaw = -22 + (still ? 0 : (float) Math.sin(time * 0.32f) * 8) + spin + lookX * 6;
        var pose = new ObservatoryPlayerModel.Pose(bodyYaw, Math.clamp(lookX * 24, -22, 22),
                Math.clamp(lookY * 14, -5, 12), still ? 0 : elapsed, still ? 0 : 1);
        ObservatoryPlayerModel.render(r, cx, feet, scale, pose, cape, PALETTE.accent);
        modelLeft = cx - 9 * scale;
        modelRight = cx + 9 * scale;
        modelTop = feet - 33 * scale;
        modelBottom = feet;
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

    // ------------------------------------------------------------------ UI

    private static final float HEADER_H = 68;

    private static void drawHeader(Renderer2D r, CinematicMenuModule module, float width, float height, float ui, float intro) {
        if (STACK.isEmpty()) return;
        float titleY = STACK.getFirst().y - HEADER_H * ui + (1 - intro) * 8 * ui;
        float titleSize = 30 * ui, markSize = 32 * ui, gap = 9 * ui;
        String title = "SATURN CLIENT";
        TextRenderer heading = r.text.withFont(TextRenderer.Font.HITMARKER);
        float titleW = heading.measure(title, titleSize).width();
        float x = STACK.getFirst().x, textX = x + markSize + gap;
        headerRight = textX + titleW;
        headerTop = titleY;

        r.textures.image(MARK, x, titleY + (titleSize - markSize) / 2 - ui, markSize, markSize, WHITE);
        int to = ObservatoryPalette.mix(PALETTE.accent, WHITE, 0.45f);
        // A slow light sweep glides across the wordmark every few seconds.
        float sweepX = textX - titleW * 0.3f + elapsed % 7 / 7 * titleW * 2.6f, sweepW = titleW * 0.09f;
        heading.drawColored(title, textX, heading.topInBox(titleY, titleSize, titleSize), titleSize, (px, py) -> {
            int base = ObservatoryPalette.mix(TEXT, to, Math.clamp((px - textX) / Math.max(1, titleW), 0, 1));
            float d = (px - sweepX - (py - titleY) * 0.35f) / sweepW;
            return ObservatoryPalette.mix(base, WHITE, (float) Math.exp(-d * d) * 0.85f);
        });
        String line = greeting() + ", " + Minecraft.getInstance().getUser().getName();
        float size = 9.5f * ui;
        r.text.draw(line, x + 2 * ui, titleY + titleSize + 9 * ui, size, 0xFFC9CCE6);
    }

    private static float splitWidth(Slot slot) {
        return slot.h;
    }

    private static boolean overDropdown(double mx, double my) {
        return DROPDOWN.value() > 0.05f && mx >= dropX && mx <= dropX + dropW && my >= dropY && my <= dropY + dropH;
    }

    private static void drawStack(Renderer2D r, CinematicMenuModule module, float ui, int mouseX, int mouseY,
                                  float delta, float intro) {
        boolean known = false;
        for (Slot slot : STACK) {
            boolean hovered = slot.active() && slot.inside(mouseX, mouseY) && !overDropdown(mouseX, mouseY);
            if (hovered || slot.widget != null && slot.widget.isFocused()) lit = slot.label;
            known |= lit.equals(slot.label);
        }
        if (!known && !STACK.isEmpty()) lit = STACK.getFirst().label;
        for (int i = 0; i < STACK.size(); i++) {
            Slot slot = STACK.get(i);
            // The buttons rise into place, one after another.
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
            SpringAnimation spring = slot.widget != null
                    ? WIDGET_HOVERS.computeIfAbsent(slot.widget, ignored -> new SpringAnimation())
                    : HOVERS.computeIfAbsent(slot.kind, ignored -> new SpringAnimation());
            float hover = Math.clamp(spring.update(lit.equals(slot.label) ? 1 : 0, 16, 1, delta), 0, 1);
            float x = slot.x - (1 - enter) * 18 * ui, y = slot.y, w = slot.w, h = slot.h;
            drawStreak(r, module, x, y, w, h, hover, ui);
            Kind iconKind = slot.kind == Kind.STACK && slot.label.toLowerCase(java.util.Locale.ROOT).contains("friend")
                    ? Kind.FRIENDS : slot.kind;
            float push = 5 * ui * hover;
            int iconColor = !enabled ? 0x66C9CCE6 : ObservatoryPalette.mix(ObservatoryPalette.mix(PALETTE.accent, WHITE, 0.30f), WHITE, hover);
            icon(r, iconKind, x + 16 * ui + push, y + h / 2, 11.5f * ui, iconColor);

            float labelSize = LABEL_SIZE * ui;
            TextRenderer label = r.text.withFont(TextRenderer.Font.HITMARKER);
            String title = slot.label.toUpperCase(java.util.Locale.ROOT);
            float labelX = x + LABEL_OFFSET * ui + push, labelY = label.topInBox(y, h, labelSize);
            label.draw(title, labelX, labelY + 1.1f * ui, labelSize, 0x73000000);
            label.draw(title, labelX, labelY, labelSize, enabled ? ObservatoryPalette.mix(0xFFD8DAEC, WHITE, hover) : 0x73F3F1FF);

            String description = description(slot.kind);
            if (description != null && hover > 0.01f) {
                float size = DETAIL_SIZE * ui;
                float descW = r.text.measure(description, size).width();
                float room = x + w - 14 * ui - (labelX + label.measure(title, labelSize).width() + 10 * ui);
                if (descW <= room) {
                    r.text.draw(description, x + w - 14 * ui - descW, r.text.topInBox(y, h, size), size, ObservatoryPalette.alpha(WHITE, 0.85f * hover));
                }
            }

            if (slot.kind == Kind.LAST_PLAYED) {
                try (var shown = r.pushOpacity(Math.max(hover, Math.clamp(DROPDOWN.value(), 0, 1)))) {
                    drawLastPlayedExtras(r, slot, x, y, w, h, ui, mouseX, mouseY, delta);
                }
            }
        }
    }

    private static void drawLastPlayedExtras(Renderer2D r, Slot slot, float x, float y, float w, float h, float ui,
                                             int mouseX, int mouseY, float delta) {
        float split = splitWidth(slot);
        boolean any = recent != null && !recent.isEmpty();
        String detail = any ? recent.getFirst().name() : "No servers yet";
        float detailSize = DETAIL_SIZE * ui;
        float labelEnd = x + LABEL_OFFSET * ui + 5 * ui
                + r.text.withFont(TextRenderer.Font.HITMARKER).measure(slot.label.toUpperCase(java.util.Locale.ROOT), LABEL_SIZE * ui).width() + 10 * ui;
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
        rowH = 27 * ui;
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
            r.blur.liquidGlass(r, dropX, y, dropW, dropH, radius, GLASS | 0xFF000000, 0, 0.86f, 0);
            r.sdf.border(dropX, y, dropW, dropH, radius, 0.8f * ui, 0x47FFFFFF);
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
                float nameSize = 9.5f * ui, addressSize = 8 * ui;
                float textX = dropX + 22 * ui;
                r.sdf.circle(dropX + 13 * ui, rowY + rowH / 2, 2.2f * ui,
                        i == 0 ? 0xFF4ADE80 : ObservatoryPalette.alpha(PALETTE.accent, 0.8f));
                float maxText = dropW - 22 * ui - 36 * ui;
                r.text.draw(clip(r, entry.name(), nameSize, maxText), textX, rowY + rowH * 0.5f - nameSize - 0.5f * ui + 2.2f * ui,
                        nameSize, TEXT);
                r.text.draw(clip(r, RecentServers.displayAddress(entry.address()), addressSize, maxText), textX,
                        rowY + rowH * 0.5f + 1.6f * ui, addressSize, MUTED);
                String join = "JOIN";
                float joinSize = 8 * ui;
                float joinW = r.text.measure(join, joinSize).width();
                r.text.draw(join, dropX + dropW - pad - 8 * ui - joinW, r.text.topInBox(rowY, rowH, joinSize), joinSize,
                        ObservatoryPalette.alpha(PALETTE.accent, 0.35f + 0.65f * hover));
            }
        }
    }

    private static final float LABEL_SIZE = 14.5f;
    private static final float DETAIL_SIZE = 8.5f;
    private static final float LABEL_OFFSET = 34;
    /** The entry that stays lit when the cursor is elsewhere. */
    private static String lit = "";

    private static TextRenderer semibold(Renderer2D r) {
        return r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
    }

    private static String description(Kind kind) {
        return switch (kind) {
            case SINGLEPLAYER -> "Your worlds";
            case MULTIPLAYER -> "Servers & LAN";
            case REALMS -> "Cloud worlds";
            case GAMBLE -> "Mines & Blackjack";
            default -> null;
        };
    }

    /** Light behind the chosen entry: a bright edge on the left that fades out toward the planet. */
    private static void drawStreak(Renderer2D r, CinematicMenuModule module, float x, float y, float w, float h, float hover, float ui) {
        if (hover <= 0.01f) return;
        int accent = PALETTE.accent | 0xFF000000, deep = ObservatoryPalette.shade(accent, 0.62f), clear = deep & 0xFFFFFF;
        float reach = w * (0.55f + 0.45f * hover), edge = 2.4f * ui, inset = 1.5f * ui;
        float top = y + inset, tall = h - inset * 2;
        r.sdf.shadow(x, top, edge, tall, edge / 2, (5 + module.hoverBloom() * 0.3f) * ui,
                ObservatoryPalette.alpha(accent, 0.9f * hover * module.hoverGlow() / 100f));
        r.gradient(x + edge, top, reach * 0.45f, tall, ObservatoryPalette.alpha(deep, 0.92f * hover), ObservatoryPalette.alpha(deep, 0.92f * hover),
                ObservatoryPalette.alpha(deep, 0.66f * hover), ObservatoryPalette.alpha(deep, 0.66f * hover), false);
        r.gradient(x + edge + reach * 0.45f, top, reach * 0.55f, tall, ObservatoryPalette.alpha(deep, 0.66f * hover),
                ObservatoryPalette.alpha(deep, 0.66f * hover), clear, clear, false);
        int hair = ObservatoryPalette.alpha(ObservatoryPalette.mix(accent, WHITE, 0.4f), 0.55f * hover), gone = hair & 0xFFFFFF;
        float thin = Math.max(r.pixelSize(), 0.5f * ui);
        r.gradient(x + edge, top, reach * 0.8f, thin, hair, hair, gone, gone, false);
        r.gradient(x + edge, top + tall - thin, reach * 0.8f, thin, hair, hair, gone, gone, false);
        r.sdf.roundedRect(x, top, edge, tall, edge / 2, ObservatoryPalette.alpha(ObservatoryPalette.mix(accent, WHITE, 0.55f), hover));
        if (hover < 0.995f && !module.lowMotion()) {
            float gx = x + reach * 0.95f * hover, gw = 26 * ui, glint = (float) Math.sin(hover * Math.PI);
            int shine = ObservatoryPalette.alpha(ObservatoryPalette.mix(accent, WHITE, 0.75f), 0.55f * glint), none = shine & 0xFFFFFF;
            r.gradient(gx - gw, top, gw, tall, none, none, shine, shine, false);
            r.gradient(gx, top, gw * 0.35f, tall, shine, shine, none, none, false);
        }
    }

    private static void drawDock(Renderer2D r, CinematicMenuModule module, float ui, int mouseX, int mouseY,
                                 float delta, float intro) {
        if (DOCK.isEmpty()) return;
        float slide = (1 - intro) * 14 * ui;
        Slot first = DOCK.getFirst(), last = DOCK.getLast();
        float y = first.y + slide, h = first.h;
        // One hairline ties the round buttons to the list above them.
        int rule = ObservatoryPalette.alpha(WHITE, 0.20f), end = rule & 0xFFFFFF;
        r.gradient(first.x, y - 7 * ui, last.x + last.w - first.x, Math.max(r.pixelSize(), 0.5f * ui), rule, rule, end, end, false);

        Slot tooltip = null;
        float tooltipHover = 0;
        for (Slot slot : DOCK) {
            if (slot.separatorBefore) {
                float sx = slot.x - dockGap / 2;
                r.fill(sx, slot.y + slide + slot.h * 0.2f, Math.max(r.pixelSize(), 0.6f), slot.h * 0.6f,
                        ObservatoryPalette.alpha(WHITE, 0.14f), false);
            }
            boolean hovered = slot.active() && slot.inside(mouseX, mouseY - slide) && !overDropdown(mouseX, mouseY);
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
            float cx = slot.x + slot.w / 2, cy = slot.y + slot.h / 2 + slide;
            int accent = slot.kind == Kind.QUIT ? DANGER : PALETTE.accent;
            float disc = slot.h / 2 * Math.max(0.01f, pop) * (1 + 0.08f * hover);
            if (hover > 0.01f) r.sdf.shadow(cx - disc, cy - disc, disc * 2, disc * 2, disc, 6 * ui, ObservatoryPalette.alpha(accent, 0.6f * hover));
            r.sdf.circle(cx, cy, disc, ObservatoryPalette.mix(0x8C0B0A1C, ObservatoryPalette.alpha(ObservatoryPalette.shade(accent, 0.62f), 0.95f), hover));
            r.sdf.border(cx - disc, cy - disc, disc * 2, disc * 2, disc, 0.6f * ui,
                    ObservatoryPalette.mix(0x40FFFFFF, ObservatoryPalette.mix(accent, WHITE, 0.55f), hover));
            int iconColor = slot.active() ? ObservatoryPalette.mix(0xFFD3D6EE, WHITE, hover) : 0x66D3D6EE;
            icon(r, slot.kind, cx, cy, 11 * ui * Math.max(0.01f, pop), iconColor);
        }

        if (tooltip != null && tooltipHover > 0.02f) {
            String label = tooltip.label;
            float size = 9 * ui;
            float tw = semibold(r).measure(label, size).width();
            float th = size + 8 * ui;
            float tx = tooltip.x + tooltip.w / 2 - (tw + 14 * ui) / 2;
            float ty = y + h + 5 * ui - (1 - tooltipHover) * 3 * ui;
            try (var fade = r.pushOpacity(tooltipHover)) {
                r.sdf.roundedRect(tx, ty, tw + 14 * ui, th, th / 2, 0xD90B0A1C);
                r.sdf.border(tx, ty, tw + 14 * ui, th, th / 2, 0.6f * ui, 0x40FFFFFF);
                semibold(r).draw(label, tx + 7 * ui, r.text.topInBox(ty, th, size), size, TEXT);
            }
        }
    }

    private static void drawAccountChip(Renderer2D r, CinematicMenuModule module, float width, float ui,
                                        int mouseX, int mouseY, float delta) {
        String name = Minecraft.getInstance().getUser().getName();
        float nameSize = 9.5f * ui;
        float h = 26 * ui;
        float textW = semibold(r).measure(name, nameSize).width();
        float y = 12 * ui;
        float w = h + 7 * ui + textW + 14 * ui;
        // On small windows the chips would run into the wordmark: show only the face there.
        float limit = headerTop < y + h + 4 * ui ? headerRight + 8 * ui : 0;
        boolean compact = width - 12 * ui - w < limit;
        if (compact) w = h;
        float x = width - 12 * ui - w;
        accountX = x; accountY = y; accountW = w; accountH = h;
        boolean accHovered = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
        float accHover = Math.clamp(ACCOUNT_HOVER.update(accHovered ? 1 : 0, 18, 1, delta), 0, 1);

        chip(r, x, y, w, h, accHover, ui);
        float face = h - 9 * ui;
        float fx = x + (compact ? 4.5f : 8) * ui, fy = y + 4.5f * ui;
        ObservatoryPlayerModel.face(r, fx, fy, face);
        float tx = x + h + 5 * ui;
        if (!compact) semibold(r).draw(name, tx, r.text.topInBox(y, h, nameSize), nameSize, WHITE);

        String themeLabel = module.skyTheme();
        float pillSize = 9.5f * ui;
        float pillTextW = semibold(r).measure(themeLabel, pillSize).width();
        float pw = 24 * ui + pillTextW + 12 * ui;
        float px = x - 8 * ui - pw;
        if (px > limit) {
            themePillX = px; themePillY = y; themePillW = pw; themePillH = h;
            boolean pillHovered = mouseX >= px && mouseX <= px + pw && mouseY >= y && mouseY <= y + h;
            float pillHover = Math.clamp(THEME_PILL_HOVER.update(pillHovered ? 1 : 0, 18, 1, delta), 0, 1);
            chip(r, px, y, pw, h, pillHover, ui);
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

    /** Small dark capsule in the same style as the round buttons. */
    private static void chip(Renderer2D r, float x, float y, float w, float h, float hover, float ui) {
        if (hover > 0.01f) r.sdf.shadow(x, y, w, h, h / 2, 6 * ui, ObservatoryPalette.alpha(PALETTE.accent, 0.5f * hover));
        r.sdf.roundedRect(x, y, w, h, h / 2, ObservatoryPalette.mix(0x8C0B0A1C,
                ObservatoryPalette.alpha(ObservatoryPalette.shade(PALETTE.accent, 0.62f), 0.95f), hover));
        r.sdf.border(x, y, w, h, h / 2, 0.6f * ui, ObservatoryPalette.mix(0x40FFFFFF, ObservatoryPalette.mix(PALETTE.accent, WHITE, 0.55f), hover));
    }

    private static void drawFooter(Renderer2D r, float width, float height, float ui, int mouseX, int mouseY) {
        float size = 8 * ui;
        String left = "Saturn Client " + version() + "   Minecraft " + minecraftVersion();
        if (dev.saturnclient.utils.network.UpdateChecker.available()) {
            left += "   •   UPDATE AVAILABLE: " + dev.saturnclient.utils.network.UpdateChecker.latestTag();
        }
        float leftW = r.text.measure(left, size).width(), leftX = STACK.isEmpty() ? 12 * ui : STACK.getFirst().x;
        String text = "Copyright Mojang AB. Do not distribute!";
        float textW = r.text.measure(text, size).width(), cy = height - size - 6 * ui;
        if (leftX + leftW + 12 * ui < width - 12 * ui - textW) {
            r.text.draw(left, leftX, cy + 1, size, ObservatoryPalette.alpha(MUTED, 0.8f));
        }
        if (credits != null) {
            float cx = width - 12 * ui - textW;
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
        float size = 9.5f * ui;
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
            case FRIENDS -> {
                // One person with a heart, so that it is not the same picture as Multiplayer.
                r.sdf.circle(cx - 1.4f * s, cy - 2.4f * s, 2.3f * s, color);
                r.sdf.roundedRect(cx - 5 * s, cy + 1.2f * s, 7.2f * s, 3.8f * s, 1.9f * s, color);
                float hx = cx + 3.6f * s, hy = cy - 1.2f * s;
                r.sdf.circle(hx - 0.85f * s, hy - 0.5f * s, 1.05f * s, color);
                r.sdf.circle(hx + 0.85f * s, hy - 0.5f * s, 1.05f * s, color);
                r.sdf.roundLine(hx - 1.15f * s, hy + 0.15f * s, hx, hy + 1.25f * s, 1.5f * s, color);
                r.sdf.roundLine(hx + 1.15f * s, hy + 0.15f * s, hx, hy + 1.25f * s, 1.5f * s, color);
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
            case GAMBLE -> {
                int ink = ObservatoryPalette.alpha(0xFF17131F, (color >>> 24) / 255f);
                CardArt.die(r, cx - 1.9f * s, cy - 1.7f * s, 6.4f * s, 5, -14, color, ink);
                CardArt.die(r, cx + 2.7f * s, cy + 2.3f * s, 5.4f * s, 3, 16, ObservatoryPalette.mix(color, ObservatoryPalette.alpha(StarArt.GOLD, (color >>> 24) / 255f), .55f), ink);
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
