package dev.saturnclient.gui.screens;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.audio.SaturnSounds;
import dev.saturnclient.audio.UiSounds;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.systems.modules.client.ClickGuiModule;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/** A window over the game in the style of the menu's pages, for the utility bots that need more than settings. */
abstract class WorkScreen extends Screen {
    static final float W = 620, H = 400;

    private static final SystemToast.SystemToastId NO_WORLD = new SystemToast.SystemToastId();

    private record Spot(float x, float y, float w, float h, Runnable click, Runnable rightClick) {
        boolean contains(float px, float py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    /** A scrolling list; its height is only known once it was drawn. */
    static final class Scroll {
        private float x, y, w, h, most, target, value;

        void top() {
            target = value = 0;
        }
    }

    private final Screen parent;
    private final boolean fromMenu;
    private final FrameClock clock = new FrameClock();
    private final List<Spot> spots = new ArrayList<>();
    private final List<Scroll> scrolls = new ArrayList<>();
    protected Renderer2D r;
    protected float mouseX, mouseY, delta;
    private Scroll clipped;
    private float left, top, scale = 1, age, lastX, lastY;
    private boolean still;
    private String reached = "";
    private final java.util.Map<String, Float> glows = new java.util.HashMap<>();

    WorkScreen(String title, Screen current) {
        super(Component.literal(title));
        fromMenu = current instanceof OgModernScreen;
        parent = current instanceof OgModernScreen menu ? menu.returnTo() : current;
    }

    /** Minecraft only knows its items once a world was joined; before that these windows have nothing to show. */
    static boolean needsWorld() {
        if (Items.STONE.builtInRegistryHolder().areComponentsBound()) return false;
        UiSounds.play(SaturnSounds.REJECT);
        SystemToast.addOrUpdate(Minecraft.getInstance().gui.toastManager(), NO_WORLD, Component.literal("Join a world first"),
                Component.literal("Then you can open this."));
        return true;
    }

    @Override
    public void onClose() {
        UiSounds.play(SaturnSounds.PANEL_CLOSE);
        minecraft.gui.setScreen(parent);
        if (fromMenu) SaturnClient.MODULES.get(ClickGuiModule.class).setEnabled(true);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // Everything is drawn below.
    }

    @Override
    public final void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        delta = Math.min(clock.nextDelta(), .1f);
        still = SaturnClient.MODULES.get(ClickGuiModule.class).reduceMotion();
        age += delta;
        scale = Math.min(Math.min(width / (W + 24), height / (H + 24)), 1.6f);
        left = (width - W * scale) / 2;
        top = (height - H * scale) / 2;
        this.mouseX = (mouseX - left) / scale;
        this.mouseY = (mouseY - top) / scale;
        spots.clear();
        scrolls.clear();
        if (age <= delta) UiSounds.play(SaturnSounds.PANEL_OPEN);
        try (var renderer = new Renderer2D(graphics)) {
            r = renderer;
            r.fill(0, 0, width, height, 0x90000000);
            graphics.pose().pushMatrix();
            graphics.pose().translate(left, top);
            graphics.pose().scale(scale, scale);
            if (!still && age < .4f) {
                // The window grows the last bit to its size.
                float pop = .94f + .06f * UiFx.out(age / .34f);
                graphics.pose().translate(W / 2, H / 2);
                graphics.pose().scale(pop, pop);
                graphics.pose().translate(-W / 2, -H / 2);
            }
            try (var fade = r.pushOpacity(still ? 1 : FrameClock.smoothStep(Math.clamp(age / .18f, 0, 1)))) {
                r.sdf.shadow(0, 4, W, H, 14, 18, 0x80000000);
                r.sdf.roundedRect(0, 0, W, H, 14, SaturnStyle.alpha(HudStyle.base(), 0xF4));
                r.sdf.border(0, 0, W, H, 14, 1, 0x33FFFFFF);
                PageStyle.heavy(r).draw(HudStyle.caps(title.getString()), 20, 14, 20, 0xFFFFFFFF);
                draw();
                if (!still) UiFx.trace(r, 0, 0, W, H, 14, (age - .08f) / .85f, 1.4f, SaturnStyle.accent());
            }
            graphics.pose().popMatrix();
            UiFx.draw(r, height);
        }
        String now = "";
        for (Spot spot : spots) if (spot.contains(this.mouseX, this.mouseY)) now = Math.round(spot.x()) + "," + Math.round(spot.y());
        boolean moved = mouseX != lastX || mouseY != lastY;
        if (moved && !now.isEmpty() && !now.equals(reached)) UiSounds.play(SaturnSounds.HOVER);
        lastX = mouseX;
        lastY = mouseY;
        reached = now;
    }

    abstract void draw();

    // ------------------------------------------------------------------ parts

    /** One line next to the title. */
    void hint(String line) {
        float x = 20 + PageStyle.heavy(r).measure(HudStyle.caps(title.getString()), 20).width() + 14;
        text(line, x, 14, 22, 10.5f, W - x - 16, 0xFFB4B6C6, false);
    }

    /** Registers something to click and says whether the mouse is on it. */
    boolean spot(float x, float y, float w, float h, Runnable click) {
        return spot(x, y, w, h, click, null);
    }

    boolean spot(float x, float y, float w, float h, Runnable click, Runnable rightClick) {
        float from = y, to = y + h;
        if (clipped != null) {
            from = Math.max(from, clipped.y);
            to = Math.min(to, clipped.y + clipped.h);
            if (to <= from) return false;
        }
        var spot = new Spot(x, from, w, to - from, click, rightClick);
        spots.add(spot);
        return spot.contains(mouseX, mouseY);
    }

    void button(String text, float x, float y, float w, float h, boolean main, Runnable click) {
        String id = Math.round(x) + "," + Math.round(w) + text;
        float goal = spot(x, y, w, h, click) ? 1 : 0, lit = still ? goal : FrameClock.approach(glows.getOrDefault(id, 0f), goal, 18, delta);
        glows.put(id, lit);
        PageStyle.button(r, text, x, y, w, h, lit, main);
    }

    void row(float x, float y, float w, float h, boolean hot, boolean chosen) {
        r.sdf.roundedRect(x, y, w, h, 7, chosen ? SaturnStyle.alpha(SaturnStyle.accent(), 0x55) : hot ? 0x24FFFFFF : 0x12FFFFFF);
        if (chosen) r.sdf.border(x, y, w, h, 7, 1, SaturnStyle.accent());
    }

    void item(ItemStack stack, float x, float y, float size) {
        var pose = r.graphics().pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(size / 16, size / 16);
        r.graphics().item(stack, 0, 0);
        pose.popMatrix();
    }

    /** Text that ends in dots when it does not fit. */
    void text(String text, float x, float y, float h, float size, float room, int color, boolean strong) {
        var font = strong ? PageStyle.semibold(r) : r.text;
        String shown = text;
        while (shown.length() > 1 && font.measure(shown.length() == text.length() ? shown : shown + "...", size).width() > room) shown = shown.substring(0, shown.length() - 1);
        if (shown.length() < text.length()) shown = shown.stripTrailing() + "...";
        font.draw(shown, x, font.topInBox(y, h, size), size, color);
    }

    void textRight(String text, float right, float y, float h, float size, int color) {
        var font = PageStyle.semibold(r);
        font.draw(text, right - font.measure(text, size).width(), font.topInBox(y, h, size), size, color);
    }

    /** Draws rows inside a frame that scrolls; {@code rows} gets the top of the first one. */
    void list(Scroll scroll, float x, float y, float w, float h, float content, java.util.function.Consumer<Float> rows) {
        scroll.x = x;
        scroll.y = y;
        scroll.w = w;
        scroll.h = h;
        scroll.most = Math.max(0, content - h);
        scroll.target = Math.clamp(scroll.target, 0, scroll.most);
        scroll.value = FrameClock.approach(scroll.value, scroll.target, 18, delta);
        scrolls.add(scroll);
        clipped = scroll;
        try (var clip = r.clips.push(x, y, w, h)) {
            rows.accept(y - scroll.value);
        }
        clipped = null;
        if (scroll.most > 0) {
            float thumb = Math.max(20, h * h / content);
            r.sdf.roundedRect(x + w + 3, y + (h - thumb) * scroll.value / scroll.most, 2.5f, thumb, 1.2f, 0x88FFFFFF);
        }
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        float x = (float) (event.x() - left) / scale, y = (float) (event.y() - top) / scale;
        boolean right = event.button() == InputConstants.MOUSE_BUTTON_RIGHT;
        if (!right && event.button() != InputConstants.MOUSE_BUTTON_LEFT) return true;
        for (int i = spots.size() - 1; i >= 0; i--) {
            Spot spot = spots.get(i);
            Runnable action = right ? spot.rightClick() : spot.click();
            if (!spot.contains(x, y) || action == null) continue;
            UiFx.tap(event.x(), event.y());
            UiSounds.play(SaturnSounds.CLICK);
            action.run();
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        float px = (float) (x - left) / scale, py = (float) (y - top) / scale;
        for (Scroll scroll : scrolls) {
            if (px >= scroll.x && px < scroll.x + scroll.w && py >= scroll.y && py < scroll.y + scroll.h) scroll.target -= (float) vertical * 50;
        }
        return true;
    }
}
