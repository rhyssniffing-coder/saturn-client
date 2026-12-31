package dev.saturnclient.gui.screens;

import dev.saturnclient.audio.UiSounds;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.StarArt;
import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.BindModeSetting;
import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ChoiceSetting;
import dev.saturnclient.settings.ColorSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.Setting;
import dev.saturnclient.settings.SettingLabels;
import dev.saturnclient.settings.SliderSetting;
import dev.saturnclient.settings.StringSetting;
import dev.saturnclient.systems.bots.AdvancedSettings;
import dev.saturnclient.systems.bots.AutoBotModule;
import dev.saturnclient.systems.bots.BotQueue;
import dev.saturnclient.systems.bots.BotStatusModule;
import dev.saturnclient.systems.bots.CartBotModule;
import dev.saturnclient.systems.bots.CrystalBotModule;
import dev.saturnclient.systems.bots.DiamondSmpBotModule;
import dev.saturnclient.systems.bots.ElytraMaceBotModule;
import dev.saturnclient.systems.bots.RocketMaceBotModule;
import dev.saturnclient.systems.bots.SmpBotModule;
import dev.saturnclient.systems.bots.SpearMaceBotModule;
import dev.saturnclient.systems.bots.SwordBotModule;
import dev.saturnclient.systems.bots.UtilityBot;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.ModuleManager;
import dev.saturnclient.systems.stars.BotUnlock;
import dev.saturnclient.systems.stars.StarBank;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The Bots page: pick a bot from a row of pictures, see it as a figure, and set it up in a panel beside it. */
final class BotsPage {
    /** What the menu does for this page. */
    interface Host {
        BindSetting listening();

        void listen(BindSetting bind);

        /** Switches a bot, or rattles its padlock while it is locked. */
        void toggle(Module module);

        /** How far the padlock is pushed aside at the moment. */
        float shake(Module module);

        void click();

        void toggled(boolean on);

        /** One figure makes room for the next. */
        void swipe();
    }

    private record Target(String id, float x, float y, float w, float h, Runnable action) {
        boolean contains(float px, float py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    private static final float WIDTH = PageStyle.WIDTH;
    private static final float PANEL = 470;
    private static final float PANEL_GAP = 18;
    private static final float PAD = 18;
    private static final float HEAD = 132;
    private static final float FOOT = 46;
    private static final float SLOT = 56;
    private static final float SLOT_GAP = 8;
    private static final float ICONS_Y = 98;
    private static final float FIGURE_Y = 164;
    private static final int INK = 0xFFFFFFFF, SOFT = 0xFFB4B6C6, FAINT = 0xFF85879A;

    private final ModuleManager manager;
    private final Host host;
    private BotFigure figure = new BotFigure(0), other = new BotFigure(1);
    private final List<Target> targets = new ArrayList<>();
    private final Map<String, Float> motions = new HashMap<>();
    private final Map<Identifier, Boolean> pictures = new HashMap<>();
    /** The bot shown in each of the two tabs. */
    private final Module[] shown = new Module[2];
    private boolean utility;
    private boolean panelOpen, looks, advanced;
    private float panel, scroll, scrollTarget, contentHeight, bodyTop, bodyHeight;
    private float pageX, pageY, scale = 1, height, mouseX, mouseY, delta, time;
    private float turn, swap = 1;
    private boolean still;

    /** The bot that is walking off, and the side it goes to: 1 when the next one comes from the right. */
    private Module leaving;
    private int way = 1;
    /** Whether the shown bot was running in the last frame, and how long ago that changed. */
    private Module watched;
    private boolean wasOn;
    private float powered = 9, panelAge = 9;

    /** What is held by the mouse: a bot's picture, the figure, or a slider. */
    private Module carried;
    private boolean carriedFar, spinning;
    private float pressX, pressY, grabTurn;
    private Setting<?> sliding;
    private float slideX, slideW;

    /** The field being typed in: a text or a number. */
    private Setting<?> typing;
    private String typed = "";

    BotsPage(ModuleManager manager, Host host) {
        this.manager = manager;
        this.host = host;
    }

    void open() {
        finishTyping(true);
        release();
        panelOpen = false;
        panel = 0;
        scroll = scrollTarget = 0;
        turn = 0;
        swap = 0;
        leaving = null;
        watched = null;
        way = 1;
        targets.clear();
    }

    // ------------------------------------------------------------------ bots

    private List<Module> bots(boolean utilityBots) {
        List<Module> all = new ArrayList<>();
        for (Module module : manager.modules()) {
            if (module.category() != Category.BOTS || module instanceof BotStatusModule) continue;
            if (module instanceof UtilityBot != utilityBots) continue;
            // Auto Bot picks among the others, so it comes first.
            if (module instanceof AutoBotModule) all.addFirst(module);
            else all.add(module);
        }
        return all;
    }

    private Module current() {
        int tab = utility ? 1 : 0;
        List<Module> all = bots(utility);
        if (!all.contains(shown[tab])) {
            shown[tab] = all.isEmpty() ? null : all.getFirst();
            // A bot that is already at work is the one to look at.
            for (Module module : all) if (module.isEnabled()) shown[tab] = module;
        }
        return shown[tab];
    }

    private void show(Module module) {
        if (module == null || module == current()) return;
        List<Module> all = bots(utility);
        go(all.indexOf(module) > all.indexOf(current()) ? 1 : -1);
        finishTyping(true);
        shown[utility ? 1 : 0] = module;
        scroll = scrollTarget = 0;
    }

    /** Sends the shown bot off, so that the next one can come in from the other side. */
    private void go(int side) {
        leaving = still ? null : current();
        way = side;
        swap = 0;
        BotFigure free = other;
        other = figure;
        figure = free;
        if (spinning) spinning = false;
        host.swipe();
    }

    void step(int direction) {
        List<Module> all = bots(utility);
        if (all.size() < 2) return;
        show(all.get(Math.floorMod(all.indexOf(current()) + direction, all.size())));
        // Going past the end still moves the way the arrow points.
        way = direction;
    }

    private void tab(boolean utilityBots) {
        if (utility == utilityBots) return;
        finishTyping(true);
        go(utilityBots ? 1 : -1);
        utility = utilityBots;
        scroll = scrollTarget = 0;
    }

    private static String title(Module module) {
        String name = module.name();
        return name.endsWith(" Bot") && !(module instanceof AutoBotModule) ? name.substring(0, name.length() - 4) : name;
    }

    private static Item tool(Module module) {
        return switch (module) {
            case AutoBotModule ignored -> Items.NETHER_STAR;
            case SwordBotModule ignored -> Items.DIAMOND_SWORD;
            case CrystalBotModule ignored -> Items.END_CRYSTAL;
            case SpearMaceBotModule ignored -> Items.NETHERITE_SPEAR;
            case ElytraMaceBotModule ignored -> Items.ELYTRA;
            case RocketMaceBotModule ignored -> Items.FIREWORK_ROCKET;
            case CartBotModule ignored -> Items.TNT_MINECART;
            case DiamondSmpBotModule ignored -> Items.DIAMOND_CHESTPLATE;
            case SmpBotModule ignored -> Items.GOLDEN_APPLE;
            default -> Items.NETHERITE_SWORD;
        };
    }

    private static Item held(Module module) {
        if (module instanceof UtilityBot bot) return bot.tool();
        return switch (module) {
            case CrystalBotModule ignored -> Items.END_CRYSTAL;
            case SpearMaceBotModule ignored -> Items.NETHERITE_SPEAR;
            case ElytraMaceBotModule ignored -> Items.MACE;
            case RocketMaceBotModule ignored -> Items.MACE;
            case CartBotModule ignored -> Items.TNT_MINECART;
            case SmpBotModule ignored -> Items.NETHERITE_SWORD;
            default -> Items.DIAMOND_SWORD;
        };
    }

    private static Item offhand(Module module) {
        if (module instanceof UtilityBot bot) return bot.offhand();
        return switch (module) {
            case SpearMaceBotModule ignored -> Items.MACE;
            case RocketMaceBotModule ignored -> Items.FIREWORK_ROCKET;
            case CartBotModule ignored -> Items.CROSSBOW;
            case DiamondSmpBotModule ignored -> Items.SHIELD;
            case SwordBotModule ignored -> Items.SHIELD;
            default -> Items.TOTEM_OF_UNDYING;
        };
    }

    // ------------------------------------------------------------------ frame

    void render(Renderer2D r, float x, float y, float width, float h, float mx, float my, float seconds, boolean reduceMotion) {
        pageX = x;
        pageY = y;
        scale = Math.max(.01f, width / WIDTH);
        height = h / scale;
        mouseX = (mx - x) / scale;
        mouseY = (my - y) / scale;
        delta = seconds;
        still = reduceMotion;
        if (!still) time += Math.min(seconds, .05f);
        targets.clear();
        Module bot = current();
        panel = ease(panel, panelOpen && bot != null ? 1 : 0, 14);
        swap = still ? 1 : Math.min(1, swap + Math.min(seconds, .05f) * 2.3f);
        powered += Math.min(seconds, .05f);
        var pose = r.graphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(x, y);
            pose.scale(scale, scale);
            float stage = WIDTH - (PANEL + PANEL_GAP) * smooth(panel);
            drawTabs(r, stage);
            if (bot == null) {
                PageStyle.semibold(r).centeredInBox("No utility bots yet", 0, height * .42f, stage, 24, 17, INK);
                r.text.centeredInBox("Bots that build, mine and trade will show up here.", 0, height * .42f + 26, stage, 20, 11.5f, SOFT);
            } else {
                drawStage(r, bot, stage);
                if (panel > .01f) drawPanel(r, bot);
                drawCarried(r, stage);
            }
        } finally {
            pose.popMatrix();
        }
    }

    private void drawTabs(Renderer2D r, float stage) {
        float w = 104, x = stage / 2 - w, y = 0;
        r.sdf.roundedRect(x - 3, y, w * 2 + 6, 36, 12, 0x66000000);
        r.sdf.border(x - 3, y, w * 2 + 6, 36, 12, 1, 0x24FFFFFF);
        float slide = motion("tab-slide", utility);
        r.sdf.roundedRect(x + w * slide, y + 3, w, 30, 9, SaturnStyle.accent());
        String[] names = {"Combat", "Utility"};
        for (int i = 0; i < 2; i++) {
            boolean tab = i == 1;
            float hover = target("tab" + i, x + w * i, y + 3, w, 30, () -> tab(tab));
            float lit = i == 0 ? 1 - slide : slide;
            int ink = SaturnStyle.mix(SaturnStyle.mix(SOFT, INK, hover), HudStyle.on(SaturnStyle.accent()), lit);
            PageStyle.semibold(r).centeredInBox(names[i], x + w * i, y + 3, w, 30, 12.5f, ink);
        }
    }

    private void drawStage(Renderer2D r, Module bot, float stage) {
        float middle = stage / 2;
        BotLook look = look(bot);
        int color = color(look);
        boolean locked = bot.locked();
        float seen = still ? 1 : smooth(Math.clamp((swap - .18f) / .45f, 0, 1)), glide = way * (1 - seen) * 46;
        // The name follows its bot.
        try (var name = r.pushOpacity(seen)) {
            PageStyle.heavy(r).centeredInBox(HudStyle.caps(title(bot)), glide, 45, stage, 30, 25, INK);
        }
        String about = BotQueue.waiting(bot) ? "Switched on. Starts by itself when you join a world or server." : bot.description();
        if (r.text.measure(about, 11).width() > stage - 20) about = cut(r, about, 11, stage - 20);
        r.text.centeredInBox(about, glide * .5f, 74, stage, 18, 11, SaturnStyle.alpha(SOFT, seen));

        drawFigure(r, bot, look, color, stage, locked);
        drawIcons(r, bot, stage);

        // Arrows on both sides of the figure.
        float arrowY = FIGURE_Y + (height - FIGURE_Y - 60) / 2 - 20;
        for (int i = 0; i < 2; i++) {
            int direction = i == 0 ? -1 : 1;
            float x = i == 0 ? 8 : stage - 48;
            float hover = target("arrow" + i, x, arrowY, 40, 40, () -> step(direction));
            r.sdf.circle(x + 20, arrowY + 20, 20, PageStyle.glow(0x12, 0x30, hover));
            r.sdf.border(x, arrowY, 40, 40, 20, 1, PageStyle.glow(0x22, 0x70, hover));
            float tip = x + 20 + direction * (7 + 2 * hover), cy = arrowY + 20;
            r.sdf.roundLine(x + 20 - direction * 7, cy, tip, cy, 1.8f, INK);
            r.sdf.roundLine(tip, cy, tip - direction * 5, cy - 5, 1.8f, INK);
            r.sdf.roundLine(tip, cy, tip - direction * 5, cy + 5, 1.8f, INK);
        }

        // One bar with everything needed to start: state, switch, settings.
        float barW = 318, barH = 46, x = middle - barW / 2, y = height - barH - 2;
        r.sdf.roundedRect(x, y, barW, barH, 16, 0xA6101116);
        r.sdf.border(x, y, barW, barH, 16, 1, 0x33FFFFFF);
        float on = motion("on" + bot.name(), BotQueue.on(bot));
        int lamp = BotQueue.waiting(bot) ? StarArt.GOLD : 0xFF5BE38C;
        int state = locked ? StarArt.GOLD : SaturnStyle.mix(0xFF6E7082, lamp, on);
        if (on > .01f) r.sdf.shadow(x + 18, y + barH / 2 - 4, 8, 8, 4, 8, SaturnStyle.alpha(lamp, on));
        r.sdf.circle(x + 22, y + barH / 2, 4, state);
        PageStyle.semibold(r).draw(locked ? "LOCKED" : BotQueue.waiting(bot) ? "WAITING" : bot.isEnabled() ? "ONLINE" : "OFFLINE", x + 34,
                PageStyle.semibold(r).topInBox(y, barH, 11.5f), 11.5f, SaturnStyle.mix(SOFT, INK, on));
        if (locked) StarArt.padlock(r, x + 147 + host.shake(bot) / scale, y + barH / 2, 24, 0, StarArt.GOLD, 1);
        else drawSwitch(r, x + 125, y + barH / 2 - 11, 44, 22, on);
        target("power", x + 8, y + 5, 172, barH - 10, () -> host.toggle(bot));
        float hover = target("settings", x + barW - 128, y + 6, 122, barH - 12, () -> panel(!panelOpen || looks, false));
        r.sdf.roundedRect(x + barW - 128, y + 6, 122, barH - 12, 11, PageStyle.glow(0x16, 0x34, Math.max(hover, panel)));
        r.sdf.border(x + barW - 128, y + 6, 122, barH - 12, 11, 1, PageStyle.glow(0x24, 0x66, hover));
        sliders(r, x + barW - 108, y + barH / 2, INK);
        PageStyle.semibold(r).draw("Settings", x + barW - 88, PageStyle.semibold(r).topInBox(y, barH, 12.5f), 12.5f, INK);

        // The look of the figure, and the note that tells what a running bot is doing.
        // With the panel open there is no room for them, and the panel has a tab for the look.
        float room = 1 - Math.min(1, panel * 2.5f);
        if (room <= .01f) return;
        try (var fade = r.pushOpacity(room)) {
            drawExtras(r, stage, y);
        }
    }

    private void drawExtras(Renderer2D r, float stage, float y) {
        float hover = target("look", 4, y + 6, 92, 34, () -> panel(true, true));
        PageStyle.button(r, "Customize", 4, y + 6, 92, 34, hover, false);
        for (Module module : manager.modules()) {
            if (!(module instanceof BotStatusModule) || module.locked()) continue;
            float w = 122, cx = stage - w - 4;
            float over = target("thoughts", cx, y + 6, w, 34, () -> host.toggle(module));
            PageStyle.button(r, "", cx, y + 6, w, 34, over, false);
            PageStyle.semibold(r).draw("Thoughts", cx + 13, PageStyle.semibold(r).topInBox(y + 6, 34, 11), 11, SaturnStyle.mix(SOFT, INK, over));
            drawSwitch(r, cx + w - 43, y + 15, 32, 16, motion("thoughts-on", module.isEnabled()));
        }
    }

    private void drawIcons(Renderer2D r, Module bot, float stage) {
        List<Module> all = bots(utility);
        float pitch = Math.min(SLOT + SLOT_GAP, (stage - 8) / Math.max(1, all.size()));
        float x = (stage - pitch * all.size()) / 2;
        // One frame that slides to the chosen bot.
        float place = ease("place" + utility, Math.max(0, all.indexOf(bot)), 16), fx = x + pitch * (place + .5f), fy = ICONS_Y + SLOT / 2;
        r.sdf.shadow(fx - 25, fy - 25, 50, 50, 13, 9, SaturnStyle.alpha(SaturnStyle.accent(), .45f));
        r.sdf.roundedRect(fx - 27, fy - 27, 54, 54, 13, SaturnStyle.alpha(SaturnStyle.mix(HudStyle.base(), SaturnStyle.accent(), .30f), .92f));
        r.sdf.border(fx - 27, fy - 27, 54, 54, 13, 1.4f, SaturnStyle.accent());
        for (Module module : all) {
            boolean chosen = module == bot;
            float hover = target("bot" + module.name(), x, ICONS_Y, pitch, SLOT + 4, () -> { });
            float lit = motion("chosen" + module.name(), chosen);
            float cx = x + pitch / 2, cy = ICONS_Y + SLOT / 2, size = 34 + 5 * hover + 8 * lit;
            boolean away = module == carried && carriedFar;
            int tint = away ? 0x38FFFFFF : module.locked() ? 0xFF4C4C58 : SaturnStyle.mix(0xFFA2A4B0, 0xFFFFFFFF, Math.max(hover, lit));
            drawPicture(r, module, cx - size / 2, cy - size / 2, size, tint);
            if (module.locked()) StarArt.padlock(r, cx + 15 + host.shake(module) / scale, cy + 13, 16, 0, StarArt.GOLD, 1);
            else if (BotQueue.on(module)) {
                r.sdf.circle(cx + 20, cy - 19, 5.5f, 0xFF101116);
                r.sdf.circle(cx + 20, cy - 19, 3.8f, BotQueue.waiting(module) ? StarArt.GOLD : 0xFF5BE38C);
            }
            x += pitch;
        }
        for (Module module : all) {
            if (motions.getOrDefault("bot" + module.name(), 0f) < .5f || module == bot || carriedFar) continue;
            float cx = (stage - pitch * all.size()) / 2 + pitch * (all.indexOf(module) + .5f);
            tip(r, module.name(), Math.clamp(cx, 70, stage - 70), ICONS_Y + SLOT + 4);
        }
    }

    private void drawPicture(Renderer2D r, Module module, float x, float y, float size, int tint) {
        Identifier item = BuiltInRegistries.ITEM.getKey(module instanceof UtilityBot bot ? bot.tool() : tool(module));
        Identifier picture = item.withPath("textures/item/" + item.getPath() + ".png");
        if (!exists(picture)) picture = item.withPath("textures/block/" + item.getPath() + ".png");
        if (exists(picture)) r.textures.pixelArt(picture, x, y, size, tint);
        else PageStyle.heavy(r).centeredInBox(title(module).substring(0, 1), x, y, size, size, size * .7f, tint);
    }

    private boolean exists(Identifier picture) {
        return pictures.computeIfAbsent(picture, id -> Minecraft.getInstance().getResourceManager().getResource(id).isPresent());
    }

    private void drawFigure(Renderer2D r, Module bot, BotLook look, int color, float stage, boolean locked) {
        float middle = stage / 2, top = FIGURE_Y, bottom = height - 66, h = bottom - top, floor = bottom - 12;
        if (watched == bot && wasOn != BotQueue.on(bot)) {
            powered = 0;
            if (BotQueue.on(bot) && r.opacity() > .9f) {
                UiFx.wave(pageX + middle * scale, pageY + (top + h * .5f) * scale, h * .62f * scale, color);
            }
        }
        if (watched != bot) powered = 9;
        watched = bot;
        wasOn = BotQueue.on(bot);
        float awake = motion("awake" + bot.name(), BotQueue.on(bot));
        if (look.stage.equals("Spotlight")) {
            for (int i = 0; i < 6; i++) {
                float w = 190 - i * 22, inner = 1 - i / 6f;
                r.sdf.shadow(middle - w / 2, top + h * .30f, w, h * .55f, 60, 60, SaturnStyle.alpha(color, .07f + .03f * (1 - inner)));
            }
        } else if (look.stage.equals("Rings")) {
            for (int i = 0; i < 3; i++) {
                float radius = h * (.27f + .10f * i) + (still ? 0 : (float) Math.sin(time * 1.4f - i) * 4);
                r.sdf.border(middle - radius, top + h / 2 - radius, radius * 2, radius * 2, radius, 1.4f, SaturnStyle.alpha(color, .42f - .11f * i));
                float angle = time * (.5f - .12f * i) + i * 2.1f;
                r.sdf.circle(middle + (float) Math.cos(angle) * radius, top + h / 2 + (float) Math.sin(angle) * radius, 3.6f - .6f * i, color);
            }
        }
        if (awake > .01f && !still) {
            // Sparks of light rise round a bot that is at work.
            for (int i = 0; i < 18; i++) {
                float a = StarArt.hash(i * 3 + 5), b = StarArt.hash(i * 7 + 2), rise = (time * (.16f + .16f * a) + b) % 1;
                float px = middle + (i % 2 == 0 ? 1 : -1) * (54 + 74 * StarArt.hash(i * 13 + 1)) + (float) Math.sin(time * 1.3f + i) * 5;
                float py = floor - rise * h * .86f, dot = 1 + 1.3f * a;
                float light = awake * (float) Math.sin(rise * Math.PI);
                r.sdf.shadow(px - dot, py - dot, dot * 2, dot * 2, dot, 5, SaturnStyle.alpha(color, .8f * light));
                r.sdf.circle(px, py, dot, SaturnStyle.alpha(SaturnStyle.mix(color, 0xFFFFFFFF, .6f), .9f * light));
            }
        }
        // A soft disc of light under the feet, brighter while the bot is running.
        if (!look.stage.equals("Plain")) {
            r.sdf.shadow(middle - 90, floor - 3, 180, 6, 3, 16 + 10 * awake, SaturnStyle.alpha(color, .45f + .4f * awake));
            r.sdf.roundedRect(middle - 84, floor - 1, 168, 2.5f, 1.2f, SaturnStyle.alpha(SaturnStyle.mix(color, 0xFFFFFFFF, .4f), .75f));
        }
        r.sdf.shadow(middle - 48, floor - 3, 96, 8, 4, 10, 0xB0000000);

        boolean over = carried != null && carriedFar && overStage(stage);
        if (over) r.sdf.border(middle - 120, top + 4, 240, h - 4, 22, 2, SaturnStyle.alpha(color, .8f));
        float hover = target("figure", middle - 110, top, 220, h, () -> { });
        if (look.turning && !spinning && !still) turn = (turn + delta * 34) % 360;
        else if (!spinning && !look.turning) turn = ease(turn, Math.round(turn / 360) * 360, 5);

        // The next bot walks in from one side, turns to the front and stops; the last one walks off on the other.
        float in = still ? 1 : UiFx.out(Math.clamp((swap - .06f) / .94f, 0, 1)), away = still ? 1 : Math.clamp(swap / .42f, 0, 1);
        float reach = Math.min(stage / 2 - 60, 250), slide = way * (1 - in) * reach;
        float boxW = Math.min(stage - 100, 420), boxH = h * (.42f + .58f * in);
        if (leaving != null && away >= 1) leaving = null;
        float nod = powered < .8f && !BotQueue.on(bot) && !still ? (float) Math.sin(powered / .8f * Math.PI) : 0;
        figure.nod = nod;
        figure.walk = Math.min(.55f, (1 - in) * 1.4f);
        figure.swing = !still && BotQueue.on(bot) && powered < .92f ? powered < .44f ? powered / .44f : powered < .48f ? .001f : (powered - .48f) / .44f : 0;
        float lookX = still ? 0 : (mouseX - middle) / 14, lookY = still ? 0 : (mouseY - top - h * .25f) / 18;
        r.graphics().nextStratum();
        boolean solid = r.opacity() > .4f;
        if (solid && leaving != null) {
            BotLook old = look(leaving);
            float gone = away * away, size = h * (1 - .72f * gone), x = middle - way * gone * (reach + 40);
            other.nod = other.swing = 0;
            other.walk = .55f;
            other.draw(r, old, held(leaving), offhand(leaving), color(old), pageX + (x - boxW / 2) * scale, pageY + (bottom - size) * scale,
                    boxW * scale, size * scale, way * 80 * Math.min(1, away * 2.2f), 0, 0, time);
        }
        boolean drawn = solid && figure.draw(r, look, held(bot), offhand(bot), color, pageX + (middle + slide - boxW / 2) * scale,
                pageY + (bottom - boxH) * scale, boxW * scale, boxH * scale, turn - 14 + way * 80 * (1 - in), spinning ? 0 : lookX * in, lookY * in, time);
        r.graphics().nextStratum();
        if (solid && !drawn) drawPicture(r, bot, middle - 70, top + h / 2 - 70, 140, INK);

        if (locked) {
            BotUnlock unlock = BotUnlock.of(bot);
            float w = 250, y = floor - 92, x = middle - w / 2;
            r.sdf.shadow(x, y, w, 66, 14, 14, 0x90000000);
            r.sdf.roundedRect(x, y, w, 66, 14, 0xE6101116);
            r.sdf.border(x, y, w, 66, 14, 1.2f, 0x90FFC94D);
            StarArt.padlock(r, x + 28 + host.shake(bot) / scale, y + 32, 28, 0, StarArt.GOLD, 1);
            if (unlock != null) {
                PageStyle.semibold(r).draw("Opens at " + BotUnlock.format(unlock.points) + " points", x + 52, y + 13, 12, INK);
                r.sdf.roundedRect(x + 52, y + 41, w - 70, 6, 3, 0x33FFFFFF);
                float filled = (w - 70) * unlock.progress(StarBank.points());
                if (filled > 1) r.sdf.roundedRect(x + 52, y + 41, Math.max(6, filled), 6, 3, StarArt.GOLD);
            }
        } else if (over) {
            tip(r, "Drop to switch to " + title(carried), middle, top + 12);
        } else if (hover > .5f && !spinning && !panelOpen) {
            r.text.centeredInBox("Drag to turn", middle - 80, top + 2, 160, 16, 10, SaturnStyle.alpha(0xFFFFFFFF, .55f * hover));
        }
    }

    private void drawCarried(Renderer2D r, float stage) {
        if (carried == null || !carriedFar) return;
        r.graphics().nextStratum();
        r.sdf.shadow(mouseX - 24, mouseY - 24, 48, 48, 12, 12, 0x90000000);
        r.sdf.roundedRect(mouseX - 26, mouseY - 26, 52, 52, 13, 0xD0181A22);
        r.sdf.border(mouseX - 26, mouseY - 26, 52, 52, 13, 1.6f, SaturnStyle.accent());
        drawPicture(r, carried, mouseX - 19, mouseY - 19, 38, INK);
    }

    private boolean overStage(float stage) {
        return mouseX > stage / 2 - 170 && mouseX < stage / 2 + 170 && mouseY > FIGURE_Y && mouseY < height - 56;
    }

    // ------------------------------------------------------------------ settings panel

    private void panel(boolean open, boolean look) {
        finishTyping(true);
        if (looks != look) scroll = scrollTarget = 0;
        if (open && !panelOpen) panelAge = -.1f;
        panelOpen = open;
        if (open) looks = look;
    }

    private void drawPanel(Renderer2D r, Module bot) {
        float in = smooth(panel), x = WIDTH - PANEL + (1 - in) * 60;
        try (var fade = r.pushOpacity(in)) {
            // Clicks on the panel must not reach what lies under it.
            target("panel", x, 0, PANEL, height, () -> { });
            r.sdf.shadow(x, 6, PANEL, height - 6, 16, 16, 0x50000000);
            r.sdf.roundedRect(x, 0, PANEL, height, 16, 0xD6121319);
            r.sdf.border(x, 0, PANEL, height, 16, 1, 0x3AFFFFFF);
            if (!still && panelOpen) UiFx.trace(r, x, 0, PANEL, height, 16, panelAge / .85f, 1.4f, SaturnStyle.accent());
            panelAge += Math.min(delta, .05f);
            var bold = PageStyle.semibold(r);
            bold.draw(bot instanceof UtilityBot ? "UTILITY BOT" : "COMBAT BOT", x + PAD, 13, 9.5f, HudStyle.accent());
            bold.draw(bot.name(), x + PAD, 27, 18, INK);
            r.text.drawWrapped(bot.description(), x + PAD, 52, 10.5f, PANEL - PAD * 2 - 10, SOFT);
            float close = target("close", x + PANEL - 42, 12, 30, 30, () -> panel(false, looks));
            PageStyle.button(r, "", x + PANEL - 42, 12, 30, 30, close, false);
            float cx = x + PANEL - 27;
            r.sdf.roundLine(cx - 4, 23, cx + 4, 31, 1.6f, INK);
            r.sdf.roundLine(cx + 4, 23, cx - 4, 31, 1.6f, INK);
            if (bot.locked()) StarArt.padlock(r, x + PANEL - 74 + host.shake(bot) / scale, 27, 22, 0, StarArt.GOLD, 1);
            else drawSwitch(r, x + PANEL - 96, 16, 44, 22, motions.getOrDefault("on" + bot.name(), 0f));
            target("panel-power", x + PANEL - 98, 12, 48, 30, () -> host.toggle(bot));

            String[] names = {"Settings", "Look"};
            for (int i = 0; i < 2; i++) {
                boolean look = i == 1;
                float tx = x + PAD + i * 92;
                float hover = target("sheet" + i, tx, 92, 86, 28, () -> panel(true, look));
                float lit = motion("sheet-on" + i, looks == look);
                r.sdf.roundedRect(tx, 92, 86, 28, 8, PageStyle.glow(0x0C, 0x26, Math.max(hover * .6f, lit)));
                if (lit > .01f) r.sdf.roundedRect(tx + 26, 117, 34, 2.5f, 1.2f, SaturnStyle.alpha(HudStyle.accent(), lit));
                bold.centeredInBox(names[i], tx, 92, 86, 28, 11.5f, SaturnStyle.mix(SOFT, INK, Math.max(hover, lit)));
            }

            bodyTop = HEAD;
            bodyHeight = height - HEAD - FOOT;
            scrollTarget = Math.clamp(scrollTarget, 0, Math.max(0, contentHeight - bodyHeight));
            scroll = ease(scroll, scrollTarget, 22);
            r.fill(x + PAD, HEAD - 5, PANEL - PAD * 2, 1, 0x20FFFFFF, false);
            try (var clip = r.clips.push(x + 4, bodyTop, PANEL - 8, bodyHeight)) {
                float y = bodyTop + 4 - scroll;
                float end = looks ? drawLooks(r, bot, x + PAD, y, PANEL - PAD * 2) : drawSettings(r, bot, x + PAD, y, PANEL - PAD * 2);
                contentHeight = end - y + 10;
            }
            if (contentHeight > bodyHeight + 1) {
                float thumb = Math.max(28, bodyHeight * bodyHeight / contentHeight);
                float place = bodyTop + (bodyHeight - thumb) * Math.clamp(scroll / (contentHeight - bodyHeight), 0, 1);
                r.sdf.roundedRect(x + PANEL - 9, bodyTop, 4, bodyHeight, 2, 0x18FFFFFF);
                r.sdf.roundedRect(x + PANEL - 9, place, 4, thumb, 2, HudStyle.accent());
            }

            float footY = height - FOOT;
            r.fill(x + PAD, footY + 2, PANEL - PAD * 2, 1, 0x20FFFFFF, false);
            r.text.draw(looks ? "Only you see this figure. It does not change your skin." : "Right-click a setting to reset it",
                    x + PAD, r.text.topInBox(footY + 4, FOOT - 6, 10), 10, FAINT);
            float reset = target("reset", x + PANEL - PAD - 78, footY + 10, 78, 28, () -> reset(bot));
            PageStyle.button(r, looks ? "Reset look" : "Reset all", x + PANEL - PAD - 78, footY + 10, 78, 28, reset, false);
        }
    }

    private void reset(Module bot) {
        finishTyping(false);
        if (looks) look(bot).reset(bot.name());
        else for (Setting<?> setting : bot.settings()) if (resettable(setting)) setting.reset();
        host.toggled(false);
    }

    private static boolean resettable(Setting<?> setting) {
        return !(setting instanceof ActionSetting) && !(setting instanceof BindSetting);
    }

    private float drawSettings(Renderer2D r, Module bot, float x, float y, float w) {
        if (bot instanceof UtilityBot worker) {
            List<String> lines = worker.status();
            if (!lines.isEmpty()) {
                float h = 14 + lines.size() * 18;
                r.sdf.roundedRect(x, y, w, h, 9, SaturnStyle.alpha(SaturnStyle.accent(), .14f));
                r.sdf.border(x, y, w, h, 9, 1, SaturnStyle.alpha(HudStyle.accent(), .45f));
                for (int i = 0; i < lines.size(); i++) {
                    r.text.draw(cut(r, lines.get(i), 11.5f, w - 24), x + 12, r.text.topInBox(y + 7 + i * 18, 18, 11.5f), 11.5f, i == 0 ? INK : SOFT);
                }
                y += h + 8;
            }
        }
        // The key comes first, as it is what most players set.
        y = drawSetting(r, bot, bot.bind(), "Keybind", x, y, w);
        if (bot.bind().get() != -1) y = drawSetting(r, bot, bot.bindMode(), "Key mode", x, y, w);
        List<Setting<?>> folded = new ArrayList<>();
        for (Setting<?> setting : bot.settings()) {
            if (setting == bot.bind() || setting instanceof BindModeSetting || !setting.isVisible()) continue;
            if (bot instanceof AdvancedSettings more && more.advanced(setting)) folded.add(setting);
            else y = drawSetting(r, bot, setting, setting.label(), x, y, w);
        }
        if (folded.isEmpty()) return y;
        float hover = bodyTarget("advanced", x, y + 4, w, 34, () -> advanced = !advanced);
        float open = motion("advanced-open", advanced);
        r.sdf.roundedRect(x, y + 4, w, 34, 9, PageStyle.glow(0x0E, 0x20, hover));
        PageStyle.semibold(r).draw("Advanced", x + 12, PageStyle.semibold(r).topInBox(y + 4, 34, 12.5f), 12.5f, INK);
        String count = folded.size() + (folded.size() == 1 ? " setting" : " settings");
        r.text.draw(count, x + w - 34 - r.text.measure(count, 10.5f).width(), r.text.topInBox(y + 4, 34, 10.5f), 10.5f, FAINT);
        float cx = x + w - 18, cy = y + 21, dip = 3 - 6 * open;
        r.sdf.roundLine(cx - 5, cy - dip / 2, cx, cy + dip / 2, 1.6f, INK);
        r.sdf.roundLine(cx, cy + dip / 2, cx + 5, cy - dip / 2, 1.6f, INK);
        y += 44;
        if (advanced) for (Setting<?> setting : folded) y = drawSetting(r, bot, setting, setting.label(), x, y, w);
        return y;
    }

    /** One row. Returns where the next one starts. */
    private float drawSetting(Renderer2D r, Module bot, Setting<?> setting, String name, float x, float y, float w) {
        boolean slider = setting instanceof SliderSetting, color = setting instanceof ColorSetting, text = setting instanceof StringSetting;
        float h = slider ? 54 : color ? 58 : text ? 62 : 40;
        if (y + h < bodyTop || y > bodyTop + bodyHeight) return y + h;
        String id = "row" + bot.name() + "/" + setting.name() + (setting instanceof BindModeSetting ? "#" : "");
        boolean over = inBody() && mouseX >= x - 8 && mouseX < x + w + 8 && mouseY >= y && mouseY < y + h;
        float hover = motion(id, over);
        if (hover > .01f) r.sdf.roundedRect(x - 8, y + 1, w + 16, h - 2, 9, PageStyle.glow(0, 0x0E, hover));
        var bold = PageStyle.semibold(r);
        if (resettable(setting) && !setting.isDefault()) r.sdf.circle(x - 4, y + (slider || color || text ? 16 : h / 2), 2, HudStyle.accent());
        float labelH = slider || color || text ? 32 : h;
        if (!(setting instanceof ActionSetting)) bold.draw(cut(bold, name, 12.5f, w * .55f), x + 4, bold.topInBox(y, labelH, 12.5f), 12.5f, INK);

        if (setting instanceof BooleanSetting value) {
            float box = 22, bx = x + w - box, by = y + (h - box) / 2, on = motion(id + "-on", value.get());
            bodyTarget(id + "-box", x - 8, y, w + 16, h, () -> {
                value.cycle();
                host.toggled(value.get());
            });
            r.sdf.roundedRect(bx, by, box, box, 6, PageStyle.glow(0x10, 0x24, hover));
            r.sdf.border(bx, by, box, box, 6, 1.2f, PageStyle.glow(0x40, 0x80, hover));
            if (on > .01f) {
                r.sdf.roundedRect(bx, by, box, box, 6, SaturnStyle.alpha(SaturnStyle.accent(), on));
                int ink = SaturnStyle.alpha(HudStyle.on(SaturnStyle.accent()), on);
                r.sdf.roundLine(bx + 6, by + 11.5f, bx + 9.6f, by + 15, 2, ink);
                r.sdf.roundLine(bx + 9.6f, by + 15, bx + 16, by + 7.5f, 2, ink);
            }
        } else if (setting instanceof ChoiceSetting choice) {
            stepper(r, id, SettingLabels.choice(choice.selectedChoice()), x + w - 196, y + 5, 196, direction ->
                    choice.selectChoice(BotLook.step(choice.choices(), choice.selectedChoice(), direction)));
        } else if (setting instanceof SliderSetting value) {
            boolean typingHere = typing == setting;
            float boxW = 66, bx = x + w - boxW, by = y + 6;
            float field = bodyTarget(id + "-value", bx, by, boxW, 24, () -> type(setting));
            field(r, typingHere ? typed + caret() : setting.displayValue(), bx, by, boxW, 24, field, typingHere, true);
            float lineY = y + 41, fraction = Math.clamp(value.fraction(), 0, 1), knob = x + 6 + (w - 12) * ease(id + "-at", fraction);
            r.sdf.roundedRect(x + 4, lineY - 2, w - 8, 4, 2, 0x30FFFFFF);
            r.sdf.roundedRect(x + 4, lineY - 2, Math.max(4, knob - x - 4), 4, 2, HudStyle.accent());
            r.sdf.circle(knob, lineY, 7 + hover, 0xFFFFFFFF);
            r.sdf.circle(knob, lineY, 2.8f, SaturnStyle.accent());
            bodyTarget(id + "-line", x - 4, y + 31, w + 8, 21, () -> slide(setting, x + 6, w - 12));
        } else if (setting instanceof ColorSetting value) {
            r.text.draw(value.displayValue(), x + w - 34 - r.text.measure(value.displayValue(), 11).width(), r.text.topInBox(y, 32, 11), 11, SOFT);
            r.sdf.roundedRect(x + w - 24, y + 6, 24, 20, 6, value.get() | 0xFF000000);
            r.hueBar(x + 4, y + 37, w - 8, 10);
            r.sdf.circle(x + 6 + (w - 12) * value.hue(), y + 42, 7, 0xFFFFFFFF);
            r.sdf.circle(x + 6 + (w - 12) * value.hue(), y + 42, 5, ColorSetting.rgb(value.hue(), 1, 1) | 0xFF000000);
            bodyTarget(id + "-line", x - 4, y + 32, w + 8, 22, () -> slide(setting, x + 6, w - 12));
        } else if (setting instanceof BindSetting bind) {
            boolean listening = host.listening() == bind;
            float bw = 196, bx = x + w - bw;
            float key = bodyTarget(id + "-key", bx, y + 5, bw, 30, () -> host.listen(bind));
            r.sdf.roundedRect(bx, y + 5, bw, 30, 8, listening ? SaturnStyle.alpha(SaturnStyle.accent(), .35f) : PageStyle.glow(0x10, 0x24, key));
            r.sdf.border(bx, y + 5, bw, 30, 8, 1, listening ? HudStyle.accent() : PageStyle.glow(0x26, 0x60, key));
            bold.centeredInBox(listening ? "Press a key" : bind.get() == -1 ? "Not set" : bind.displayValue(), bx, y + 5, bw, 30, 11.5f,
                    bind.get() == -1 && !listening ? SOFT : INK);
        } else if (setting instanceof StringSetting value) {
            boolean typingHere = typing == setting;
            float field = bodyTarget(id + "-text", x + 2, y + 29, w - 4, 28, () -> type(setting));
            String content = typingHere ? typed + caret() : value.get().isBlank() ? "Type here..." : value.get();
            field(r, content, x + 2, y + 29, w - 4, 28, field, typingHere, !typingHere && value.get().isBlank() ? false : null);
        } else if (setting instanceof ActionSetting) {
            float run = bodyTarget(id + "-run", x, y + 4, w, 32, () -> {
                finishTyping(true);
                setting.cycle();
            });
            PageStyle.button(r, name, x, y + 4, w, 32, run, false);
        } else {
            String value = cut(r, setting.displayValue(), 11.5f, w * .4f);
            r.text.draw(value, x + w - r.text.measure(value, 11.5f).width(), r.text.topInBox(y, h, 11.5f), 11.5f, SOFT);
            bodyTarget(id + "-cycle", x - 8, y, w + 16, h, setting::cycle);
        }
        return y + h;
    }

    /** Text or number box. Number true centres the value, false greys it out, null is ordinary text. */
    private void field(Renderer2D r, String value, float x, float y, float w, float h, float hover, boolean active, Boolean number) {
        r.sdf.roundedRect(x, y, w, h, 7, active ? 0x70000000 : PageStyle.glow(0x10, 0x20, hover));
        r.sdf.border(x, y, w, h, 7, 1, active ? HudStyle.accent() : PageStyle.glow(0x26, 0x60, hover));
        if (Boolean.TRUE.equals(number)) {
            PageStyle.semibold(r).centeredInBox(value, x, y, w, h, 11, INK);
            return;
        }
        // Long text shows its end, where typing goes on.
        while (value.length() > 1 && r.text.measure(value, 11.5f).width() > w - 20) value = value.substring(1);
        r.text.draw(value, x + 10, r.text.topInBox(y, h, 11.5f), 11.5f, number == null ? INK : FAINT);
    }

    private interface Step {
        void by(int direction);
    }

    /** A value between two arrows; a click on the value itself goes on to the next one. */
    private void stepper(Renderer2D r, String id, String value, float x, float y, float w, Step step) {
        r.sdf.roundedRect(x, y, w, 30, 8, 0x16FFFFFF);
        r.sdf.border(x, y, w, 30, 8, 1, 0x26FFFFFF);
        bodyTarget(id + "-next", x + 30, y, w - 60, 30, () -> step.by(1));
        for (int i = 0; i < 2; i++) {
            int direction = i == 0 ? -1 : 1;
            float ax = i == 0 ? x : x + w - 30;
            float hover = bodyTarget(id + "-arrow" + i, ax, y, 30, 30, () -> step.by(direction));
            if (hover > .01f) r.sdf.roundedRect(ax + 2, y + 2, 26, 26, 6, PageStyle.glow(0, 0x24, hover));
            float cx = ax + 15, cy = y + 15;
            int ink = SaturnStyle.mix(SOFT, INK, hover);
            r.sdf.roundLine(cx - 2 * direction, cy - 4, cx + 2 * direction, cy, 1.6f, ink);
            r.sdf.roundLine(cx + 2 * direction, cy, cx - 2 * direction, cy + 4, 1.6f, ink);
        }
        var bold = PageStyle.semibold(r);
        bold.centeredInBox(cut(bold, value, 11.5f, w - 66), x, y, w, 30, 11.5f, INK);
    }

    private float drawLooks(Renderer2D r, Module bot, float x, float y, float w) {
        BotLook look = look(bot);
        var bold = PageStyle.semibold(r);
        bold.draw("Skin", x + 4, bold.topInBox(y, 28, 12.5f), 12.5f, INK);
        y += 30;
        float tile = (w - 16) / 3;
        for (int i = 0; i < BotLook.SKINS.size(); i++) {
            String skin = BotLook.SKINS.get(i);
            float tx = x + i % 3 * (tile + 8), ty = y + i / 3 * 42;
            float hover = bodyTarget("skin" + i, tx, ty, tile, 34, () -> {
                look.skin = skin;
                BotLook.save();
            });
            float lit = motion("skin-on" + i, look.skin.equals(skin));
            r.sdf.roundedRect(tx, ty, tile, 34, 9, PageStyle.glow(0x10, 0x26, Math.max(hover, lit)));
            r.sdf.border(tx, ty, tile, 34, 9, 1 + .4f * lit, lit > .5f ? HudStyle.accent() : PageStyle.glow(0x24, 0x60, hover));
            bold.centeredInBox(skin, tx, ty, tile, 34, 12, SaturnStyle.mix(SOFT, INK, Math.max(hover, lit)));
        }
        y += 90;
        if (!look.skin.equals("Yours") || !look.stage.equals("Plain")) {
            bold.draw("Color", x + 4, bold.topInBox(y, 28, 12.5f), 12.5f, INK);
            String hint = look.color == 0 ? "Follows the theme" : "";
            r.text.draw(hint, x + w - r.text.measure(hint, 10.5f).width(), r.text.topInBox(y, 28, 10.5f), 10.5f, FAINT);
            y += 30;
            float pitch = w / BotLook.COLORS.length;
            for (int i = 0; i < BotLook.COLORS.length; i++) {
                int index = i, color = i == 0 ? SaturnStyle.accent() : BotLook.COLORS[i];
                float cx = x + pitch * (i + .5f), cy = y + 15;
                float hover = bodyTarget("color" + i, cx - pitch / 2, y, pitch, 30, () -> {
                    look.color = index;
                    BotLook.save();
                });
                float lit = motion("color-on" + i, look.color == i);
                if (lit > .01f) r.sdf.border(cx - 14.5f, cy - 14.5f, 29, 29, 14.5f, 1.8f, SaturnStyle.alpha(0xFFFFFFFF, lit));
                r.sdf.circle(cx, cy, 10 + hover, color);
                if (i == 0) bold.centeredInBox("T", cx - 10, cy - 10, 20, 20, 10.5f, HudStyle.on(color));
            }
            y += 42;
        }
        y = lookRow(r, "Armor", look.armor, x, y, w, direction -> look.armor = BotLook.step(BotLook.ARMOR, look.armor, direction));
        y = lookRow(r, "Pose", look.pose, x, y, w, direction -> look.pose = BotLook.step(BotLook.POSES, look.pose, direction));
        y = lookRow(r, "Background", look.stage, x, y, w, direction -> look.stage = BotLook.step(BotLook.STAGES, look.stage, direction));
        y = lookRow(r, "Turn slowly", look.turning ? "On" : "Off", x, y, w, direction -> look.turning = !look.turning);
        float hover = bodyTarget("look-all", x, y + 8, w, 34, () -> {
            List<String> names = new ArrayList<>();
            for (Module module : bots(false)) names.add(module.name());
            for (Module module : bots(true)) names.add(module.name());
            look.copyTo(names);
            host.toggled(true);
        });
        PageStyle.button(r, "Use this look for every bot", x, y + 8, w, 34, hover, true);
        return y + 48;
    }

    private float lookRow(Renderer2D r, String name, String value, float x, float y, float w, Step step) {
        PageStyle.semibold(r).draw(name, x + 4, PageStyle.semibold(r).topInBox(y, 40, 12.5f), 12.5f, INK);
        stepper(r, "look-" + name, value, x + w - 196, y + 5, 196, direction -> {
            step.by(direction);
            BotLook.save();
        });
        return y + 40;
    }

    private BotLook look(Module bot) {
        return BotLook.of(bot.name(), bots(bot instanceof UtilityBot).indexOf(bot));
    }

    private static int color(BotLook look) {
        return (look.color == 0 ? SaturnStyle.accent() : BotLook.COLORS[look.color]) | 0xFF000000;
    }

    // ------------------------------------------------------------------ small parts

    private void drawSwitch(Renderer2D r, float x, float y, float w, float h, float on) {
        r.sdf.roundedRect(x, y, w, h, h / 2, 0x66000000);
        r.sdf.roundedRect(x, y, w, h, h / 2, SaturnStyle.alpha(SaturnStyle.accent(), on));
        r.sdf.border(x, y, w, h, h / 2, 1, 0x40FFFFFF);
        r.sdf.circle(x + h / 2 + (w - h) * smooth(on), y + h / 2, h / 2 - 3, SaturnStyle.mix(0xFFC8CAD8, 0xFFFFFFFF, on));
    }

    private static void sliders(Renderer2D r, float x, float y, int ink) {
        for (int i = -1; i <= 1; i++) {
            float ly = y + i * 5;
            r.sdf.roundLine(x - 6, ly, x + 6, ly, 1.4f, ink);
            r.sdf.circle(x + (i == 0 ? 2.5f : -2.5f), ly, 2.4f, ink);
        }
    }

    private static void tip(Renderer2D r, String text, float middle, float y) {
        var bold = PageStyle.semibold(r);
        float w = bold.measure(text, 11).width() + 22;
        r.graphics().nextStratum();
        r.sdf.roundedRect(middle - w / 2, y, w, 26, 9, 0xF00C0D12);
        r.sdf.border(middle - w / 2, y, w, 26, 9, 1, 0x40FFFFFF);
        bold.centeredInBox(text, middle - w / 2, y, w, 26, 11, INK);
    }

    private static String cut(Renderer2D r, String text, float size, float width) {
        return cut(r.text, text, size, width);
    }

    private static String cut(dev.saturnclient.renderer.TextRenderer font, String text, float size, float width) {
        if (font.measure(text, size).width() <= width) return text;
        int end = text.length();
        while (end > 0 && font.measure(text.substring(0, end).stripTrailing() + "...", size).width() > width) end--;
        return text.substring(0, end).stripTrailing() + "...";
    }

    private static float smooth(float t) {
        return t * t * (3 - 2 * t);
    }

    private float ease(float now, float goal, float speed) {
        float next = still ? goal : FrameClock.approach(now, goal, speed, delta);
        return Math.abs(next - goal) < .003f ? goal : next;
    }

    private float ease(String id, float goal) {
        return ease(id, goal, 24);
    }

    private float ease(String id, float goal, float speed) {
        float next = ease(motions.getOrDefault(id, goal), goal, speed);
        motions.put(id, next);
        return next;
    }

    private float motion(String id, boolean on) {
        float next = ease(motions.getOrDefault(id, 0f), on ? 1 : 0, 18);
        motions.put(id, next);
        return next;
    }

    /** Notes something that can be clicked and gives how far it is lit by the mouse. Later ones lie on top. */
    private float target(String id, float x, float y, float w, float h, Runnable action) {
        Target target = new Target(id, x, y, w, h, action);
        targets.add(target);
        boolean free = carried == null && !spinning && sliding == null;
        return motion(id, free && target.contains(mouseX, mouseY));
    }

    /** Like target, but only the part inside the panel's list counts. */
    private float bodyTarget(String id, float x, float y, float w, float h, Runnable action) {
        float top = Math.max(y, bodyTop), bottom = Math.min(y + h, bodyTop + bodyHeight);
        return bottom <= top ? 0 : target(id, x, top, w, bottom - top, action);
    }

    private boolean inBody() {
        return mouseY >= bodyTop && mouseY < bodyTop + bodyHeight && sliding == null && carried == null;
    }

    private String caret() {
        return System.nanoTime() / 500_000_000L % 2 == 0 ? "|" : "";
    }

    // ------------------------------------------------------------------ input

    private Target at(float mx, float my) {
        float x = (mx - pageX) / scale, y = (my - pageY) / scale;
        for (int i = targets.size() - 1; i >= 0; i--) if (targets.get(i).contains(x, y)) return targets.get(i);
        return null;
    }

    /** Name of the control under the mouse, for the hover sound, or null. */
    String targetAt(float mx, float my) {
        Target target = at(mx, my);
        return target == null || target.id().equals("panel") || target.id().equals("figure") ? null : target.id();
    }

    void click(float mx, float my) {
        Target target = at(mx, my);
        if (typing != null) finishTyping(true);
        if (target == null) return;
        pressX = (mx - pageX) / scale;
        pressY = (my - pageY) / scale;
        if (target.id().equals("figure")) {
            spinning = true;
            grabTurn = turn;
            return;
        }
        for (Module module : bots(utility)) {
            if (target.id().equals("bot" + module.name())) {
                carried = module;
                carriedFar = false;
                return;
            }
        }
        target.action().run();
        if (sliding != null) drag(mx, my);
    }

    /** A right-click puts the default of the setting under the mouse back. */
    void reset(float mx, float my) {
        Target target = at(mx, my);
        Module bot = current();
        if (target == null || bot == null || !panelOpen || looks) return;
        for (Setting<?> setting : bot.settings()) {
            if (!target.id().startsWith("row" + bot.name() + "/" + setting.name() + (setting instanceof BindModeSetting ? "#-" : "-"))) continue;
            finishTyping(false);
            if (setting instanceof BindSetting bind) bind.bind(-1);
            else if (resettable(setting)) setting.reset();
            host.toggled(false);
            return;
        }
    }

    boolean dragging() {
        return carried != null || spinning || sliding != null;
    }

    void drag(float mx, float my) {
        float x = (mx - pageX) / scale, y = (my - pageY) / scale;
        if (spinning) turn = grabTurn - (x - pressX) * .9f;
        else if (carried != null && Math.hypot(x - pressX, y - pressY) > 8) carriedFar = true;
        else if (sliding instanceof SliderSetting slider) {
            slider.setFraction(Math.clamp((x - slideX) / slideW, 0, 1));
            UiSounds.slide(slider, (x - slideX) / slideW);
        }
        else if (sliding instanceof ColorSetting color) {
            color.select(Math.clamp((x - slideX) / slideW, 0, 1), Math.max(.35f, color.saturation()), Math.max(.5f, color.brightness()));
        }
    }

    void release() {
        if (carried != null) {
            float stage = WIDTH - (PANEL + PANEL_GAP) * smooth(panel);
            Module picked = carried;
            boolean pick = !carriedFar || overStage(stage);
            carried = null;
            carriedFar = false;
            if (pick && picked != current()) {
                show(picked);
            }
        }
        spinning = false;
        sliding = null;
    }

    private void slide(Setting<?> setting, float x, float w) {
        sliding = setting;
        slideX = x;
        slideW = w;
    }

    void scroll(double amount) {
        if (panelOpen && mouseX > WIDTH - PANEL) {
            scrollTarget = Math.clamp(scrollTarget - (float) amount * 60, 0, Math.max(0, contentHeight - bodyHeight));
        } else if (amount != 0) {
            step(amount > 0 ? -1 : 1);
        }
    }

    void power() {
        if (current() != null) host.toggle(current());
    }

    void settings() {
        panel(!panelOpen, false);
        host.click();
    }

    /** Closes what is open on the page. False when there was nothing. */
    boolean back() {
        if (!panelOpen) return false;
        panel(false, looks);
        return true;
    }

    boolean typing() {
        return typing != null;
    }

    private void type(Setting<?> setting) {
        typing = setting;
        typed = setting instanceof IntSetting number ? number.typedValue() : setting instanceof StringSetting text ? text.get() : "";
    }

    void finishTyping(boolean apply) {
        Setting<?> setting = typing;
        typing = null;
        if (!apply || setting == null) return;
        if (setting instanceof StringSetting text) text.setValue(typed.strip());
        else if (setting instanceof IntSetting number && !typed.isBlank()) {
            try {
                number.setTyped(Double.parseDouble(typed.strip()));
            } catch (NumberFormatException ignored) {
                // Not a number: the old value stays.
            }
        }
    }

    void type(int codepoint) {
        boolean number = !(typing instanceof StringSetting);
        boolean fits = number ? codepoint >= '0' && codepoint <= '9' || codepoint == '.' || codepoint == '-' : codepoint >= 32 && codepoint < 127;
        if (fits && typed.length() < (number ? 8 : 64)) typed += (char) codepoint;
    }

    void key(int key, boolean control) {
        switch (key) {
            case InputConstants.KEY_ESCAPE -> finishTyping(false);
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> finishTyping(true);
            case InputConstants.KEY_BACKSPACE -> {
                if (!typed.isEmpty()) typed = control ? "" : typed.substring(0, typed.length() - 1);
            }
            case InputConstants.KEY_V -> {
                if (control) Minecraft.getInstance().keyboardHandler.getClipboard().codePoints().forEach(this::type);
            }
            default -> {
            }
        }
    }

    String subtitle() {
        int on = 0, all = 0;
        for (Module module : manager.modules()) {
            if (module.category() != Category.BOTS || module instanceof BotStatusModule) continue;
            all++;
            if (module.isEnabled()) on++;
            if (BotQueue.waiting(module)) return title(module) + " starts when you join a world";
        }
        return on == 0 ? all + " bots, none running" : on == 1 ? "1 bot running" : on + " bots running";
    }
}
