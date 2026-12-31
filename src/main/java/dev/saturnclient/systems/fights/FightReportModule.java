package dev.saturnclient.systems.fights;

import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.hud.HudPlacement;
import dev.saturnclient.utils.player.InputTaps;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** HUD scoreboard of the running fight: hits, longest combo, crits, pots, pearls, and the moment a fight was lost. */
public final class FightReportModule extends Module implements PlacedHudElement {
    private static final String TITLE = "FIGHT  REPORT";
    private static final String[] NAMES = {"HITS", "COMBO", "CRITS", "POTS", "PEARLS"};
    private static final int CELLS = NAMES.length;
    private static final float HEAD = 17;
    private static final float BODY = 34;
    private static final float FOOT = 17;
    private static final float CELL = 44;
    private static final float GAP = 2;
    private static final float PADDING = 7;
    private static final float HEAD_SIZE = 10.5f;
    private static final float VALUE_SIZE = 18;
    private static final float NAME_SIZE = 8;
    private static final float FOOT_SIZE = 10.5f;
    private static final int LOST = 0xFFE5484D;
    /** Seconds a cell stays lit after its number went up. */
    private static final float FLASH = 0.35f;

    private final BindSetting resetKey = addSetting(new BindSetting("Reset key"));
    private final BooleanSetting everyDuel = addSetting(new BooleanSetting("Reset at every new duel", false));
    private final BooleanSetting moment = addSetting(new BooleanSetting("Show how you lost", true));
    private final HudPlacement placement = new HudPlacement(0.5f, 0.12f, false).withCenterSnap();
    private final FrameClock clock = new FrameClock();
    private final int[] shown = new int[CELLS];
    private final float[] flash = new float[CELLS];
    private boolean pressed;

    public FightReportModule() {
        super("Fight Report", "Counts your hits, longest combo, crits, pots and pearls, and shows when you lost the fight. The reset key starts it over.",
                Category.RENDER);
    }

    @Override
    public HudPlacement placement() {
        return placement;
    }

    @Override
    protected void onEnable() {
        FightTracker.takeFresh();
        clock.reset();
    }

    @Override
    protected void onDisable() {
        stopDragging();
    }

    @Override
    public void tick(Minecraft client) {
        if (FightTracker.takeFresh() && everyDuel.get()) FightTracker.startOver();
        boolean down = resetKey.get() != -1 && (resetKey.isDown() || InputTaps.tapped(resetKey.get()));
        if (down && !pressed && client.gui.screen() == null && client.getWindow().isFocused()) FightTracker.reset();
        pressed = down;
    }

    @Override
    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!isEnabled() || client.player == null || client.gui.hud.isHidden()) {
            placement.clearSize();
            stopDragging();
            clock.reset();
            return;
        }
        if (!HudPlacement.canDrag(client)) stopDragging();
        float delta = clock.nextDelta();
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.scale(placement.renderScale(client));
        try (var renderer = new Renderer2D(graphics)) {
            draw(renderer, client, delta);
        } finally {
            pose.popMatrix();
        }
    }

    /** A title strip with the state of the fight, five numbers under it, and how the last fight was lost at the bottom. */
    private void draw(Renderer2D renderer, Minecraft client, float delta) {
        var report = FightTracker.report();
        int[] values = {report.hits(), report.combo(), report.crits(), report.pots(), report.pearls()};
        Fight last = FightTracker.fighting() ? null : FightTracker.last();
        boolean lost = last != null && !last.won;
        String foot = !moment.get() || !lost || last.lostTo.isEmpty() ? "" : lostText(last);
        float footLean = foot.isEmpty() ? 0 : HudStyle.lean(FOOT + GAP);
        float bodyLean = HudStyle.lean(BODY + GAP);
        float bodyWidth = CELLS * CELL + (CELLS - 1) * GAP + HudStyle.lean(BODY);
        float footWidth = foot.isEmpty() ? 0 : renderer.text.measure(foot, FOOT_SIZE).width() + PADDING * 2 + HudStyle.lean(FOOT) + 6;
        float width = Math.max(footLean + bodyWidth + bodyLean, footWidth);
        // The numbers keep their place when the last line comes and goes.
        float height = HEAD + GAP + BODY + (foot.isEmpty() ? 0 : GAP + FOOT);
        placement.updateAnchored(client, width, height, HEAD + GAP + BODY);
        float x = placement.x() + footLean, y = placement.y();
        int accent = SaturnStyle.accent();

        float headX = x + bodyLean, headWidth = bodyWidth;
        HudStyle.solid(renderer, headX, y, headWidth, HEAD, HudStyle.dark());
        var heavy = HudStyle.heavy(renderer, TITLE);
        float tagWidth = heavy.measure(TITLE, HEAD_SIZE).width() + PADDING * 2 + HudStyle.lean(HEAD);
        HudStyle.slab(renderer, headX, y, tagWidth, HEAD, accent);
        heavy.centeredInBox(TITLE, headX, y, tagWidth, HEAD, HEAD_SIZE, HudStyle.on(accent));
        String state = FightTracker.fighting() ? time(FightTracker.seconds()) : last == null ? "READY"
                : (last.won ? "WON  " : "LOST  ") + time(last.seconds);
        int stateColor = lost ? HudStyle.readable(LOST) : last != null ? HudStyle.accent() : SaturnStyle.text();
        var stateFont = HudStyle.heavy(renderer, state);
        stateFont.draw(state, headX + headWidth - HudStyle.lean(HEAD) - PADDING - stateFont.measure(state, HEAD_SIZE).width(),
                stateFont.topInBox(y, HEAD, HEAD_SIZE), HEAD_SIZE, stateColor);

        float bodyY = y + HEAD + GAP;
        float cellWidth = CELL + HudStyle.lean(BODY);
        for (int i = 0; i < CELLS; i++) {
            if (values[i] > shown[i]) flash[i] = FLASH;
            shown[i] = values[i];
            flash[i] = Math.max(0, flash[i] - delta);
            float lit = flash[i] / FLASH;
            float cellX = x + i * (CELL + GAP);
            HudStyle.solid(renderer, cellX, bodyY, cellWidth, BODY, SaturnStyle.alpha(SaturnStyle.mix(HudStyle.base(), accent, 0.55f * lit), 0xE0));
            String value = Integer.toString(values[i]);
            // The number stands on the upper half of the slanted block, the name on the lower one.
            float slide = HudStyle.lean(BODY) / 4;
            float size = VALUE_SIZE * Math.min(1, (CELL - 6) / Math.max(1, HudStyle.heavy(renderer, value).measure(value, VALUE_SIZE).width()));
            HudStyle.heavy(renderer, value).centeredInBox(value, cellX + slide, bodyY + 1, cellWidth, BODY * 0.62f, size, SaturnStyle.text());
            HudStyle.heavy(renderer, NAMES[i]).centeredInBox(NAMES[i], cellX - slide, bodyY + BODY * 0.60f, cellWidth, BODY * 0.36f, NAME_SIZE, SaturnStyle.muted());
        }
        if (foot.isEmpty()) return;
        float footX = placement.x(), footY = bodyY + BODY + GAP;
        HudStyle.solid(renderer, footX, footY, footWidth, FOOT, HudStyle.dark());
        HudStyle.slab(renderer, footX, footY, HudStyle.lean(FOOT) + 5, FOOT, LOST);
        renderer.text.draw(foot, footX + HudStyle.lean(FOOT) / 2 + PADDING + 6, renderer.text.topInBox(footY, FOOT, FOOT_SIZE), FOOT_SIZE, SaturnStyle.text());
    }

    private static String lostText(Fight fight) {
        return "Lost it at " + time(fight.lostAt) + ": " + fight.lostTo + ", -" + hearts(fight.lostHealth);
    }

    /** "3.5 hearts". */
    public static String hearts(float health) {
        float hearts = Math.round(health) / 2f;
        String number = hearts == Math.rint(hearts) ? Integer.toString((int) hearts) : Float.toString(hearts);
        return number + (hearts == 1 ? " heart" : " hearts");
    }

    public static String time(int seconds) {
        return seconds / 60 + (seconds % 60 < 10 ? ":0" : ":") + seconds % 60;
    }

    @Override
    public float cornerRadius() {
        return HudStyle.RADIUS;
    }
}
