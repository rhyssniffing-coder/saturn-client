package dev.saturnclient.systems.bots;

import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.stars.BotUnlock;
import dev.saturnclient.utils.hud.HudPlacement;

import dev.saturnclient.systems.utility.WorkBotModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** HUD note with what the running bot is doing and why. Can be dragged like the other HUD elements. */
public final class BotStatusModule extends Module implements PlacedHudElement {
    private static final float TAG_HEIGHT = 15;
    private static final float MAIN_HEIGHT = 21;
    private static final float REASON_HEIGHT = 15;
    private static final float TAG_SIZE = 10;
    private static final float TITLE_SIZE = 13;
    private static final float REASON_SIZE = 10;
    private static final float PADDING = 7;
    private final BooleanSetting reasons = addSetting(new BooleanSetting("Show reasons", true));
    private final HudPlacement placement = new HudPlacement(0.5f, 0.7f, false).withCenterSnap();

    public BotStatusModule() {
        super("Bot Thoughts", "Shows what the running bot is doing and why.", Category.BOTS);
    }

    @Override
    public boolean locked() {
        return BotUnlock.locked(this);
    }

    @Override
    public HudPlacement placement() {
        return placement;
    }

    @Override
    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        PvpBotModule bot = PvpBotModule.active();
        WorkBotModule worker = bot == null ? WorkBotModule.active() : null;
        boolean editing = HudPlacement.canDrag(client);
        if (!isEnabled() || client.player == null || client.gui.hud.isHidden() || bot == null && worker == null && !editing) {
            placement.clearSize();
            stopDragging();
            return;
        }
        if (!editing) stopDragging();
        String name = worker != null ? HudStyle.caps(worker.name()) : bot == null ? "BOT  THOUGHTS" : HudStyle.caps((AutoBotModule.running() ? "Auto " : "") + bot.name());
        String doing = worker != null ? worker.doing() : bot == null ? "Waiting for a bot" : bot.doing();
        String reason = !reasons.get() ? "" : worker != null ? worker.why() : bot == null ? "shown while a bot is running" : bot.why();
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.scale(placement.renderScale(client));
        try (var renderer = new Renderer2D(graphics)) {
            draw(renderer, client, name, doing, reason);
        } finally {
            pose.popMatrix();
        }
    }

    /** Laid out like a caption on the news: a name tag on top, what the bot does under it, and why on a last thin strip. */
    private void draw(Renderer2D renderer, Minecraft client, String name, String doing, String reason) {
        var tag = HudStyle.heavy(renderer, name);
        var bold = renderer.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
        float tagWidth = tag.measure(name, TAG_SIZE).width() + PADDING * 2 + HudStyle.lean(TAG_HEIGHT);
        float mainWidth = bold.measure(doing, TITLE_SIZE).width() + PADDING * 2 + HudStyle.lean(MAIN_HEIGHT);
        float whyWidth = reason.isEmpty() ? 0 : renderer.text.measure(reason, REASON_SIZE).width() + PADDING * 2 + HudStyle.lean(REASON_HEIGHT);
        float height = TAG_HEIGHT + MAIN_HEIGHT + (reason.isEmpty() ? 0 : REASON_HEIGHT);
        float lean = HudStyle.lean(height);
        float whyX = 0;
        float mainX = reason.isEmpty() ? 0 : HudStyle.lean(REASON_HEIGHT);
        float tagX = mainX + HudStyle.lean(MAIN_HEIGHT);
        float width = Math.max(Math.max(tagX + tagWidth, mainX + mainWidth), Math.max(whyX + whyWidth, lean + 90));
        placement.updateAnchored(client, width, height, height);
        float x = placement.x();
        float y = placement.y();
        int accent = SaturnStyle.accent();
        float mainY = y + TAG_HEIGHT;
        HudStyle.solid(renderer, x + mainX, mainY, Math.max(mainWidth, tagWidth), MAIN_HEIGHT, HudStyle.dark());
        HudStyle.solid(renderer, x + tagX, y, tagWidth, TAG_HEIGHT, accent);
        tag.draw(name, x + tagX + HudStyle.lean(TAG_HEIGHT) / 2 + PADDING, tag.topInBox(y, TAG_HEIGHT, TAG_SIZE), TAG_SIZE, HudStyle.on(accent));
        bold.draw(doing, x + mainX + HudStyle.lean(MAIN_HEIGHT) / 2 + PADDING, bold.topInBox(mainY, MAIN_HEIGHT, TITLE_SIZE), TITLE_SIZE, SaturnStyle.text());
        if (reason.isEmpty()) return;
        float whyY = mainY + MAIN_HEIGHT;
        HudStyle.slab(renderer, x + whyX, whyY, whyWidth, REASON_HEIGHT, SaturnStyle.alpha(HudStyle.base(), 0xA0));
        renderer.text.draw(reason, x + whyX + HudStyle.lean(REASON_HEIGHT) / 2 + PADDING, renderer.text.topInBox(whyY, REASON_HEIGHT, REASON_SIZE),
                REASON_SIZE, SaturnStyle.text());
    }

    @Override
    public float cornerRadius() {
        return HudStyle.RADIUS;
    }
}
