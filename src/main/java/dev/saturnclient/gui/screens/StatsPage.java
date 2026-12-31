package dev.saturnclient.gui.screens;

import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.systems.fights.Fight;
import dev.saturnclient.systems.fights.FightHistory;
import dev.saturnclient.systems.fights.FightReportModule;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The Stats page: wins, streaks and K/D of every gamemode, a graph over time, and the latest duels. */
final class StatsPage {
    private enum Range {
        WEEK("7 days", 7), MONTH("30 days", 30), ALL("All time", 0);

        final String title;
        final int days;

        Range(String title, int days) {
            this.title = title;
            this.days = days;
        }
    }

    private enum Who {
        ALL("Everything"), ME("Me"), BOTS("Bots");

        final String title;

        Who(String title) {
            this.title = title;
        }
    }

    private enum Metric {
        DUELS("Duels"), RATE("Win rate"), RATIO("K/D"), STREAK("Win streak");

        final String title;

        Metric(String title) {
            this.title = title;
        }
    }

    /** Adds up any number of fights, oldest first. */
    private static final class Sum {
        int won, lost, streak, best, hits, combo;

        void add(Fight fight) {
            if (fight.won) {
                won++;
                best = Math.max(best, ++streak);
            } else {
                lost++;
                streak = 0;
            }
            hits += fight.hits;
            combo = Math.max(combo, fight.combo);
        }

        int count() {
            return won + lost;
        }

        float rate() {
            return count() == 0 ? 0 : won * 100f / count();
        }

        float ratio() {
            return won / (float) Math.max(1, lost);
        }
    }

    /** One step on the time axis. Streak is the one at its end. */
    private static final class Step {
        final LocalDate from;
        final Sum sum = new Sum();
        int streak;

        Step(LocalDate from) {
            this.from = from;
        }
    }

    private record Mode(String name, Sum sum) {
    }

    private record Target(String id, float x, float y, float w, float h, Runnable action) {
        boolean contains(float px, float py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    private static final String EVERY = "";
    private static final float WIDTH = PageStyle.WIDTH;
    private static final float GAP = 12;
    private static final float SIDE = 250;
    private static final float MODE_ROW = 48;
    private static final float FILTER = 32;
    private static final float TILE = 68;
    private static final float ROW = 30;
    private static final float PAD = 16;
    private static final int QUIET = 0xFFA8AABA;
    private static final int LOSSES = 0xFF7C7E92;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter MOMENT = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH);

    private final List<Target> targets = new ArrayList<>();
    private final Map<String, Float> motions = new HashMap<>();
    private String mode = EVERY;
    private Range range = Range.MONTH;
    private Who who = Who.ALL;
    private Metric metric = Metric.DUELS;

    /** What is on the page, counted again only when a choice or the history changes. */
    private String counted = "";
    private List<Mode> modes = List.of();
    private Sum total = new Sum();
    private List<Step> steps = List.of();
    private List<Fight> recent = List.of();
    private int stepDays = 1;

    private float modeScroll, modeTarget, modeRoom, listScroll, listTarget, listRoom, listTop;
    private float pageX, pageY, scale = 1, height, mouseX, mouseY, delta, grown;
    private boolean still;

    void open() {
        counted = "";
        targets.clear();
        modeScroll = modeTarget = listScroll = listTarget = 0;
        grown = 0;
    }

    String subtitle() {
        return "Your duels in every gamemode, counted by itself and kept on this computer.";
    }

    // ------------------------------------------------------------------ counting

    private void count() {
        var history = FightHistory.shared();
        LocalDate today = LocalDate.now();
        String key = history.version() + "/" + mode + "/" + range + "/" + who + "/" + today;
        if (key.equals(counted)) return;
        counted = key;
        grown = 0;
        LocalDate first = range == Range.ALL ? null : today.minusDays(range.days - 1);
        Map<String, Sum> sums = new HashMap<>();
        List<Fight> chosen = new ArrayList<>();
        Sum everything = new Sum();
        total = new Sum();
        for (Fight fight : history.fights()) {
            if (who == Who.ME && fight.bot || who == Who.BOTS && !fight.bot) continue;
            if (first != null && day(fight).isBefore(first)) continue;
            everything.add(fight);
            sums.computeIfAbsent(fight.mode, name -> new Sum()).add(fight);
            if (!mode.equals(EVERY) && !mode.equals(fight.mode)) continue;
            total.add(fight);
            chosen.add(fight);
        }
        // A gamemode without a duel in this range stays in the list as long as it is the chosen one.
        if (!mode.equals(EVERY)) sums.computeIfAbsent(mode, name -> new Sum());
        modes = new ArrayList<>();
        sums.forEach((name, sum) -> modes.add(new Mode(name, sum)));
        modes.sort(Comparator.comparingInt((Mode entry) -> -entry.sum().count()).thenComparing(Mode::name));
        modes.addFirst(new Mode(EVERY, everything));
        recent = chosen.reversed();
        steps(chosen, first, today);
    }

    private void steps(List<Fight> chosen, LocalDate first, LocalDate today) {
        LocalDate from = first != null ? first : chosen.isEmpty() ? today : day(chosen.getFirst());
        if (from.isAfter(today.minusDays(6))) from = today.minusDays(6);
        long days = ChronoUnit.DAYS.between(from, today) + 1;
        stepDays = days <= 31 ? 1 : days <= 217 ? 7 : (int) Math.ceil(days / 31.0);
        // The last step always ends today.
        int count = (int) Math.ceil(days / (double) stepDays);
        from = today.minusDays((long) count * stepDays - 1);
        steps = new ArrayList<>();
        for (int i = 0; i < count; i++) steps.add(new Step(from.plusDays((long) i * stepDays)));
        var running = new Sum();
        int at = 0;
        for (Fight fight : chosen) {
            int step = Math.clamp(ChronoUnit.DAYS.between(from, day(fight)) / stepDays, 0, count - 1);
            for (; at < step; at++) steps.get(at).streak = running.streak;
            running.add(fight);
            steps.get(step).sum.add(fight);
        }
        for (; at < count; at++) steps.get(at).streak = running.streak;
    }

    private static LocalDate day(Fight fight) {
        return Instant.ofEpochMilli(fight.time).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    // ------------------------------------------------------------------ page

    void render(Renderer2D r, float x, float y, float width, float h, float mx, float my, float seconds, boolean reduceMotion) {
        pageX = x;
        pageY = y;
        scale = Math.max(.01f, width / WIDTH);
        height = h / scale;
        mouseX = (mx - x) / scale;
        mouseY = (my - y) / scale;
        delta = seconds;
        still = reduceMotion;
        targets.clear();
        count();
        grown = still ? 1 : Math.min(1, grown + Math.min(seconds, .05f) / .5f);
        var pose = r.graphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(x, y);
            pose.scale(scale, scale);
            drawModes(r);
            float left = SIDE + GAP, room = WIDTH - left;
            float next = 0;
            segments(r, "range", Range.values(), range, left, next, 88, value -> value.title, value -> range = value);
            segments(r, "who", Who.values(), who, WIDTH - Who.values().length * 88 - 4, next, 88, value -> value.title, value -> who = value);
            next += FILTER + GAP;
            drawTiles(r, left, next, room);
            next += TILE + GAP;
            float list = Math.clamp(height * .30f, PAD * 2 + 20 + ROW * 2, PAD * 2 + 20 + ROW * 6);
            drawGraph(r, left, next, room, height - next - GAP - list);
            drawRecent(r, left, height - list, room, list);
        } finally {
            pose.popMatrix();
        }
    }

    private void drawModes(Renderer2D r) {
        PageStyle.card(r, 0, 0, SIDE, height, 0);
        float top = 8;
        modeRoom = height - top * 2;
        float content = modes.size() * MODE_ROW;
        modeTarget = Math.clamp(modeTarget, 0, Math.max(0, content - modeRoom));
        modeScroll = still ? modeTarget : FrameClock.approach(modeScroll, modeTarget, 22, delta);
        try (var clip = r.clips.push(0, top, SIDE, modeRoom)) {
            for (int i = 0; i < modes.size(); i++) {
                Mode entry = modes.get(i);
                float y = top + i * MODE_ROW - modeScroll;
                if (y + MODE_ROW <= top || y >= top + modeRoom) continue;
                boolean chosen = entry.name().equals(mode);
                float visible = Math.max(y, top);
                float hover = target("mode" + entry.name(), 8, visible, SIDE - 16, Math.min(y + MODE_ROW, top + modeRoom) - visible, () -> {
                    mode = entry.name();
                    listTarget = 0;
                });
                int accent = SaturnStyle.accent();
                if (chosen) r.sdf.roundedRect(8, y + 2, SIDE - 16, MODE_ROW - 4, 8, SaturnStyle.alpha(accent, .30f));
                else if (hover > .01f) r.sdf.roundedRect(8, y + 2, SIDE - 16, MODE_ROW - 4, 8, SaturnStyle.alpha(0xFFFFFFFF, .07f * hover));
                if (chosen) r.sdf.border(8, y + 2, SIDE - 16, MODE_ROW - 4, 8, 1, HudStyle.accent());
                Sum sum = entry.sum();
                var bold = PageStyle.semibold(r);
                String name = entry.name().equals(EVERY) ? "All gamemodes" : entry.name();
                bold.draw(name, 20, bold.topInBox(y + 7, 18, 12.5f), 12.5f, 0xFFFFFFFF);
                r.text.draw(sum.won + " won, " + sum.lost + " lost", 20, r.text.topInBox(y + 25, 14, 10), 10, QUIET);
                String ratio = sum.count() == 0 ? "-" : decimal(sum.ratio());
                right(r, ratio, SIDE - 20, y + 7, 18, 13, 0xFFFFFFFF, true);
                right(r, "K/D", SIDE - 20, y + 25, 14, 10, QUIET, false);
            }
        }
    }

    private void drawTiles(Renderer2D r, float x, float y, float width) {
        boolean any = total.count() > 0;
        String[][] tiles = {
                {"Wins", Integer.toString(total.won), total.lost + (total.lost == 1 ? " loss" : " losses")},
                {"Win rate", any ? Math.round(total.rate()) + "%" : "-", "of " + total.count() + (total.count() == 1 ? " duel" : " duels")},
                {"K/D", any ? decimal(total.ratio()) : "-", total.won + " to " + total.lost},
                {"Win streak", Integer.toString(total.streak), "best " + total.best},
                {"Hits a duel", any ? Integer.toString(Math.round(total.hits / (float) total.count())) : "-", "longest combo " + total.combo},
        };
        float w = (width - GAP * (tiles.length - 1)) / tiles.length;
        for (int i = 0; i < tiles.length; i++) {
            float left = x + i * (w + GAP);
            PageStyle.card(r, left, y, w, TILE, 0);
            r.text.draw(tiles[i][0], left + 12, r.text.topInBox(y + 8, 14, 10), 10, QUIET);
            String value = tiles[i][1];
            // The heavy type has no dash.
            var font = value.equals("-") ? PageStyle.semibold(r) : HudStyle.heavy(r, value);
            font.draw(value, left + 12, font.topInBox(y + 24, 24, 21), 21, 0xFFFFFFFF);
            r.text.draw(tiles[i][2], left + 12, r.text.topInBox(y + 48, 14, 10), 10, QUIET);
        }
    }

    // ------------------------------------------------------------------ graph

    private void drawGraph(Renderer2D r, float x, float y, float width, float h) {
        PageStyle.card(r, x, y, width, h, 0);
        segments(r, "metric", Metric.values(), metric, x + PAD, y + 12, 86, value -> value.title, value -> {
            metric = value;
            grown = 0;
        });
        int won = HudStyle.accent();
        if (metric == Metric.DUELS) {
            float at = x + width - PAD;
            at -= legend(r, "Lost", at, y + 12, LOSSES) + 14;
            legend(r, "Won", at, y + 12, won);
        } else {
            String unit = metric == Metric.STREAK ? "at the end of each " : "for each ";
            right(r, unit + (stepDays == 1 ? "day" : stepDays == 7 ? "week" : stepDays + " days"), x + width - PAD, y + 12, FILTER, 10.5f, QUIET, false);
        }
        float left = x + PAD + 34, right = x + width - PAD - 6, top = y + 58, bottom = y + h - 30;
        if (bottom - top < 30) return;
        if (total.count() == 0) {
            float middle = (y + 44 + y + h) / 2;
            PageStyle.semibold(r).centeredInBox("No duels to show yet", x, middle - 22, width, 22, PageStyle.TITLE, 0xFFFFFFFF);
            r.text.centeredInBox(FightHistory.shared().fights().isEmpty() ? "Fight another player and the result shows up here by itself."
                    : "Pick another gamemode or a longer time.", x, middle, width, 20, PageStyle.TEXT, QUIET);
            return;
        }
        float highest = 0;
        for (Step step : steps) highest = Math.max(highest, value(step));
        float tick = metric == Metric.RATE ? 25 : tick(highest, metric == Metric.RATIO);
        float max = metric == Metric.RATE ? 100 : Math.max(tick, (float) Math.ceil(highest / tick - 1e-4) * tick);
        for (float line = 0; line <= max + tick / 2; line += tick) {
            float place = bottom - (bottom - top) * line / max;
            r.fill(left, place, right - left, 1, line == 0 ? 0x40FFFFFF : 0x16FFFFFF, false);
            String label = metric == Metric.RATE ? Math.round(line) + "%" : line == Math.rint(line) ? Integer.toString(Math.round(line)) : decimal(line);
            right(r, label, left - 8, place - 7, 14, 9.5f, QUIET, false);
        }
        float each = (right - left) / steps.size();
        int every = Math.max(1, (int) Math.ceil(56 / each));
        for (int i = steps.size() - 1; i >= 0; i -= every) {
            r.text.centeredInBox(steps.get(i).from.format(DAY), left + i * each - 40 + each / 2, bottom + 6, 80, 14, 9.5f, QUIET);
        }
        float rise = still ? 1 : UiFx.out(grown);
        int over = mouseX >= left && mouseX < right && mouseY >= top - 10 && mouseY < bottom + 20 ? Math.clamp((int) ((mouseX - left) / each), 0, steps.size() - 1) : -1;
        if (over >= 0) r.fill(left + over * each, top, each, bottom - top, 0x12FFFFFF, false);
        if (metric == Metric.DUELS) bars(r, left, bottom, each, (bottom - top) / max * rise, won);
        else line(r, left, bottom, each, (bottom - top) / max * rise, won);
        if (over >= 0) tooltip(r, steps.get(over), left + (over + .5f) * each, top, x, width);
    }

    private float value(Step step) {
        return switch (metric) {
            case DUELS -> step.sum.count();
            case RATE -> step.sum.rate();
            case RATIO -> step.sum.ratio();
            case STREAK -> step.streak;
        };
    }

    /** A round step between grid lines that gives about four of them. */
    private static float tick(float highest, boolean fractions) {
        for (float size = fractions ? .5f : 1; ; size *= 10) {
            for (float part : new float[]{1, 2, 5}) if (highest / (size * part) <= 4) return size * part;
        }
    }

    /** Won duels stand on the axis with the lost ones on top. */
    private void bars(Renderer2D r, float left, float bottom, float each, float unit, int won) {
        float w = Math.min(26, each * .62f);
        for (int i = 0; i < steps.size(); i++) {
            Sum sum = steps.get(i).sum;
            if (sum.count() == 0) continue;
            float x = left + (i + .5f) * each - w / 2, wins = sum.won * unit, losses = sum.lost * unit;
            bar(r, x, bottom - wins, w, wins, won, sum.lost == 0);
            // Two units of space keep the parts apart without relying on their colours.
            float space = sum.won > 0 && losses > 4 ? 2 : 0;
            bar(r, x, bottom - wins - losses, w, losses - space, LOSSES, true);
        }
    }

    private static void bar(Renderer2D r, float x, float y, float w, float h, int color, boolean top) {
        if (h <= 0) return;
        float radius = top ? Math.min(4, Math.min(w, h) / 2) : 0;
        if (radius <= .5f) {
            r.fill(x, y, w, h, color, false);
            return;
        }
        // Only the end away from the axis is round.
        r.sdf.clippedRoundedRect(x, y, w, h + radius, radius, color, x - 1, y - 1, x + w + 1, y + h);
    }

    /** Days without a duel have no value, so the line runs straight to the next one that has. */
    private void line(Renderer2D r, float left, float bottom, float each, float unit, int color) {
        List<float[]> points = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            if (step.sum.count() == 0 && metric != Metric.STREAK) continue;
            points.add(new float[]{left + (i + .5f) * each, bottom - value(step) * unit});
        }
        float[] xs = new float[points.size()], ys = new float[points.size()];
        for (int i = 0; i < xs.length; i++) {
            xs[i] = points.get(i)[0];
            ys[i] = points.get(i)[1];
        }
        r.area(xs, ys, xs.length, bottom, SaturnStyle.alpha(color, .13f));
        for (int i = 0; i + 1 < xs.length; i++) r.sdf.roundLine(xs[i], ys[i], xs[i + 1], ys[i + 1], 2, color);
        if (each < 9 && xs.length > 1) return;
        for (int i = 0; i < xs.length; i++) {
            r.sdf.circle(xs[i], ys[i], 5.5f, PageStyle.card(0) | 0xFF000000);
            r.sdf.circle(xs[i], ys[i], 3.8f, color);
        }
    }

    private void tooltip(Renderer2D r, Step step, float x, float top, float cardX, float cardWidth) {
        String title = step.from.format(DAY) + (stepDays == 1 ? "" : " to " + step.from.plusDays(stepDays - 1).format(DAY));
        Sum sum = step.sum;
        String text = sum.count() == 0 ? "No duels" : sum.won + " won, " + sum.lost + " lost";
        String more = metric == Metric.STREAK ? "Streak " + step.streak : sum.count() == 0 ? "" : Math.round(sum.rate()) + "% won, K/D " + decimal(sum.ratio());
        var bold = PageStyle.semibold(r);
        float w = Math.max(bold.measure(title, 11).width(), Math.max(r.text.measure(text, 10.5f).width(), r.text.measure(more, 10.5f).width())) + 22;
        float h = more.isEmpty() ? 42 : 57;
        float left = x + 14 + w > cardX + cardWidth - 8 ? x - 14 - w : x + 14;
        r.sdf.shadow(left, top + 3, w, h, 8, 8, 0x80000000);
        r.sdf.roundedRect(left, top, w, h, 8, SaturnStyle.mix(HudStyle.base(), 0xFFFFFFFF, .12f));
        r.sdf.border(left, top, w, h, 8, 1, 0x44FFFFFF);
        bold.draw(title, left + 11, bold.topInBox(top + 6, 15, 11), 11, 0xFFFFFFFF);
        r.text.draw(text, left + 11, r.text.topInBox(top + 22, 14, 10.5f), 10.5f, 0xFFD0D2DE);
        if (!more.isEmpty()) r.text.draw(more, left + 11, r.text.topInBox(top + 37, 14, 10.5f), 10.5f, 0xFFD0D2DE);
    }

    // ------------------------------------------------------------------ latest duels

    private void drawRecent(Renderer2D r, float x, float y, float width, float h) {
        PageStyle.card(r, x, y, width, h, 0);
        var bold = PageStyle.semibold(r);
        bold.draw("Latest duels", x + PAD, bold.topInBox(y + 10, 18, 12.5f), 12.5f, 0xFFFFFFFF);
        listTop = y + 34;
        listRoom = Math.max(0, h - 34 - 8);
        listTarget = Math.clamp(listTarget, 0, Math.max(0, recent.size() * ROW - listRoom));
        listScroll = still ? listTarget : FrameClock.approach(listScroll, listTarget, 22, delta);
        if (recent.isEmpty()) {
            r.text.draw("Every decided duel is listed here.", x + PAD, r.text.topInBox(listTop, ROW, PageStyle.TEXT), PageStyle.TEXT, QUIET);
            return;
        }
        try (var clip = r.clips.push(x, listTop, width, listRoom)) {
            int first = Math.max(0, (int) (listScroll / ROW));
            for (int i = first; i < recent.size(); i++) {
                float rowY = listTop + i * ROW - listScroll;
                if (rowY >= listTop + listRoom) break;
                drawDuel(r, recent.get(i), x + PAD, rowY, width - PAD * 2);
            }
        }
        float content = recent.size() * ROW;
        if (content <= listRoom + 1) return;
        float thumb = Math.max(18, listRoom * listRoom / content);
        r.sdf.roundedRect(x + width - 8, listTop + (listRoom - thumb) * listScroll / (content - listRoom), 4, thumb, 2, 0x66FFFFFF);
    }

    private void drawDuel(Renderer2D r, Fight fight, float x, float y, float width) {
        r.fill(x, y, width, 1, 0x14FFFFFF, false);
        var bold = PageStyle.semibold(r);
        float h = ROW;
        String result = fight.won ? "Won" : "Lost";
        int fill = fight.won ? SaturnStyle.accent() : SaturnStyle.mix(HudStyle.base(), 0xFFFFFFFF, .22f);
        r.sdf.roundedRect(x, y + 6, 42, h - 12, 6, fill);
        bold.centeredInBox(result, x, y + 6, 42, h - 12, 10, fight.won ? HudStyle.on(fill) : 0xFFFFFFFF);
        String name = fight.mode + (fight.bot ? " (bot)" : "");
        bold.draw(name, x + 54, bold.topInBox(y, h, 11), 11, 0xFFFFFFFF);
        r.text.draw(FightReportModule.time(fight.seconds), x + 182, r.text.topInBox(y, h, 10.5f), 10.5f, 0xFFD0D2DE);
        r.text.draw(fight.hits + " to " + fight.taken + " hits", x + 224, r.text.topInBox(y, h, 10.5f), 10.5f, 0xFFD0D2DE);
        r.text.draw("combo " + fight.combo, x + 312, r.text.topInBox(y, h, 10.5f), 10.5f, 0xFFD0D2DE);
        String end = !fight.won && !fight.lostTo.isEmpty()
                ? "Lost at " + FightReportModule.time(fight.lostAt) + ": " + fight.lostTo + ", -" + FightReportModule.hearts(fight.lostHealth)
                : fight.guessed ? "Decided by the last health seen" : "";
        r.text.draw(end, x + 384, r.text.topInBox(y, h, 10.5f), 10.5f, QUIET);
        right(r, Instant.ofEpochMilli(fight.time).atZone(ZoneId.systemDefault()).format(MOMENT), x + width, y, h, 10.5f, QUIET, false);
    }

    // ------------------------------------------------------------------ parts

    private <T extends Enum<T>> void segments(Renderer2D r, String id, T[] values, T chosen, float x, float y, float each,
                                              java.util.function.Function<T, String> title, java.util.function.Consumer<T> pick) {
        float width = each * values.length + 4;
        r.sdf.roundedRect(x, y, width, FILTER, 9, 0x40000000);
        r.sdf.border(x, y, width, FILTER, 9, 1, 0x22FFFFFF);
        for (int i = 0; i < values.length; i++) {
            T value = values[i];
            float left = x + 2 + i * each;
            float hover = target(id + value.name(), left, y + 2, each, FILTER - 4, () -> pick.accept(value));
            boolean on = value == chosen;
            int accent = SaturnStyle.accent();
            if (on) r.sdf.roundedRect(left, y + 2, each, FILTER - 4, 7, accent);
            else if (hover > .01f) r.sdf.roundedRect(left, y + 2, each, FILTER - 4, 7, SaturnStyle.alpha(0xFFFFFFFF, .12f * hover));
            PageStyle.semibold(r).centeredInBox(title.apply(value), left, y + 2, each, FILTER - 4, 10.5f,
                    on ? HudStyle.on(accent) : SaturnStyle.mix(0xFFB4B6C6, 0xFFFFFFFF, hover));
        }
    }

    /** Draws a key of the legend that ends at {@code right} and gives its width. */
    private static float legend(Renderer2D r, String text, float right, float y, int color) {
        float w = r.text.measure(text, 10.5f).width();
        r.text.draw(text, right - w, r.text.topInBox(y, FILTER, 10.5f), 10.5f, 0xFFD0D2DE);
        r.sdf.roundedRect(right - w - 15, y + FILTER / 2 - 5, 10, 10, 3, color);
        return w + 15;
    }

    private static void right(Renderer2D r, String text, float right, float y, float h, float size, int color, boolean bold) {
        var font = bold ? PageStyle.semibold(r) : r.text;
        font.draw(text, right - font.measure(text, size).width(), font.topInBox(y, h, size), size, color);
    }

    private static String decimal(float value) {
        return String.format(Locale.ENGLISH, value >= 100 ? "%.0f" : value >= 10 ? "%.1f" : "%.2f", value);
    }

    // ------------------------------------------------------------------ input

    private float target(String id, float x, float y, float w, float h, Runnable action) {
        Target target = new Target(id, x, y, w, h, action);
        targets.add(target);
        float goal = target.contains(mouseX, mouseY) ? 1 : 0, now = motions.getOrDefault(id, 0f);
        float next = still ? goal : FrameClock.approach(now, goal, 20, delta);
        if (Math.abs(next - goal) < .01f) next = goal;
        if (next == 0) motions.remove(id);
        else motions.put(id, next);
        return next;
    }

    private Target at(float mx, float my) {
        float x = (mx - pageX) / scale, y = (my - pageY) / scale;
        for (int i = targets.size() - 1; i >= 0; i--) if (targets.get(i).contains(x, y)) return targets.get(i);
        return null;
    }

    /** Name of the control under the mouse, for the hover sound, or null. */
    String targetAt(float mx, float my) {
        Target target = at(mx, my);
        return target == null ? null : target.id();
    }

    void click(float mx, float my) {
        Target target = at(mx, my);
        if (target != null) target.action().run();
    }

    void scroll(float mx, float my, double amount) {
        float x = (mx - pageX) / scale, y = (my - pageY) / scale;
        if (x < SIDE) modeTarget -= (float) amount * MODE_ROW * 1.5f;
        else if (y >= listTop - 34) listTarget -= (float) amount * ROW * 1.5f;
    }
}
