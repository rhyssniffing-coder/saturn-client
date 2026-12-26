package dev.saturnclient.gui.screens;

import dev.saturnclient.renderer.CardArt;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.ObservatoryPalette;
import dev.saturnclient.renderer.StarArt;
import dev.saturnclient.systems.gamble.Blackjack;
import dev.saturnclient.systems.gamble.Table;
import dev.saturnclient.systems.stars.BotUnlock;
import dev.saturnclient.systems.stars.StarAudio;
import dev.saturnclient.systems.stars.StarMixer.Sound;

import java.util.ArrayList;
import java.util.List;

import static dev.saturnclient.gui.screens.GambleKit.*;

/**
 * The page of Blackjack. The rules decide a round at once; this page deals the cards one by one and only then shows
 * how it ended.
 */
final class GambleBlackjack {
    private static final float DEAL = .24f, FLIGHT = .30f, HOUSE = .45f;

    private static final class Seen {
        final Blackjack.Card card;
        /** When it leaves the shoe, and when it is turned face up. */
        float start, flip;
        float x, y;
        boolean placed, heard, turned;

        Seen(Blackjack.Card card, float start, float flip) {
            this.card = card;
            this.start = start;
            this.flip = flip;
        }
    }

    private final GambleKit kit;
    private final List<Seen> dealer = new ArrayList<>();
    private final List<List<Seen>> hands = new ArrayList<>();
    private List<BotUnlock> unlocked = List.of();
    /** Time at which the last planned card lies on the table, and at which the result is shown. */
    private float ready, resultAt = Float.MAX_VALUE;
    private boolean revealed = true;
    private float sinceResult = 99;
    private float shoeX, shoeY;

    GambleBlackjack(GambleKit kit) {
        this.kit = kit;
        if (game().state() == Blackjack.State.READY) return;
        // Coming back to a round: everything lies on the table already.
        for (var hand : game().hands()) {
            List<Seen> seen = new ArrayList<>();
            for (var card : hand.cards()) seen.add(new Seen(card, -9, -9));
            hands.add(seen);
        }
        for (int i = 0; i < game().dealer().size(); i++) dealer.add(new Seen(game().dealer().get(i), -9, i == 1 && !game().holeShown() ? Float.MAX_VALUE : -9));
        for (Seen seen : all()) seen.heard = seen.turned = true;
        if (game().state() == Blackjack.State.OVER) resultAt = -9;
    }

    private static Blackjack game() {
        return Table.BLACKJACK;
    }

    static boolean running() {
        return game().state() == Blackjack.State.PLAYING;
    }

    private List<Seen> all() {
        List<Seen> all = new ArrayList<>(dealer);
        hands.forEach(all::addAll);
        return all;
    }

    /** True when the player can press something: every card is on the table. */
    private boolean settled() {
        return kit.time >= ready;
    }

    // ------------------------------------------------------------------ play

    void deal() {
        kit.commit();
        if (running() || !revealed) return;
        if (!Table.deal(kit.bet())) {
            refuse();
            return;
        }
        StarAudio.play(Sound.CHIP, 1, .7f);
        dealer.clear();
        hands.clear();
        hands.add(new ArrayList<>());
        resultAt = Float.MAX_VALUE;
        revealed = false;
        sinceResult = 99;
        ready = kit.time + .12f;
        var first = game().hands().getFirst().cards();
        add(hands.getFirst(), first.get(0), DEAL, true);
        add(dealer, game().dealer().get(0), DEAL, true);
        add(hands.getFirst(), first.get(1), DEAL, true);
        add(dealer, game().dealer().get(1), DEAL, false);
        ready += FLIGHT - .1f;
        finish();
    }

    void play(Table.Move move) {
        if (!running() || !settled()) return;
        int turn = game().turn();
        if (!Table.play(move)) {
            refuse();
            return;
        }
        if (move == Table.Move.DOUBLE || move == Table.Move.SPLIT) StarAudio.play(Sound.CHIP, 1.05, .7f);
        ready = kit.time;
        if (move == Table.Move.SPLIT) {
            List<Seen> second = new ArrayList<>();
            second.add(hands.getFirst().removeLast());
            hands.add(second);
            ready += .2f;
            for (int i = 0; i < 2; i++) add(hands.get(i), game().hands().get(i).cards().get(1), DEAL, true);
        } else if (move != Table.Move.STAND) {
            add(hands.get(turn), game().hands().get(turn).cards().getLast(), DEAL, true);
        }
        if (move != Table.Move.STAND) ready += FLIGHT - .1f;
        finish();
    }

    private void add(List<Seen> to, Blackjack.Card card, float wait, boolean open) {
        to.add(new Seen(card, ready, open ? ready + FLIGHT * .55f : Float.MAX_VALUE));
        ready += wait;
    }

    /** Pays a round that is over, and plans the dealer's cards and the moment the result is shown. */
    private void finish() {
        if (running()) return;
        unlocked = Table.settle();
        kit.held = game().payout();
        ready += .15f;
        dealer.get(1).flip = ready;
        ready += HOUSE;
        for (int i = 2; i < game().dealer().size(); i++) add(dealer, game().dealer().get(i), HOUSE, true);
        ready += .12f;
        resultAt = ready;
    }

    private void reveal() {
        revealed = true;
        sinceResult = 0;
        kit.held = 0;
        kit.unlocks.addAll(unlocked);
        unlocked = List.of();
        int won = game().payout() - game().staked();
        boolean natural = game().hands().getFirst().result() == Blackjack.Result.BLACKJACK;
        if (won > 0) {
            StarAudio.play(natural || won >= 5000 ? Sound.BIG_WIN : Sound.WIN, 1, .75f);
            kit.burst(kit.width / 2, handY, natural ? 64 : 34, natural ? 1.9f : 1.2f, false);
        } else if (won < 0) {
            StarAudio.play(Sound.BUST, 1, .6f);
        } else {
            StarAudio.play(Sound.CHIP, .85, .7f);
        }
    }

    // ------------------------------------------------------------------ drawing

    private float handY;

    void draw(float top) {
        float ui = kit.ui, bar = 48 * ui, x = 14 * ui, w = kit.width - 28 * ui, y = top, h = kit.height - top - bar - 8 * ui;
        if (!revealed && kit.time >= resultAt) reveal();
        if (kit.time >= resultAt) sinceResult += kit.delta;
        table(x, y, w, h);
        float cw = Math.min(48 * ui, h * .30f / CardArt.RATIO), ch = cw * CardArt.RATIO;
        shoeX = x + w - 20 * ui - cw / 2;
        shoeY = y + 14 * ui + ch / 2;
        for (int i = 3; i >= 0; i--) CardArt.card(kit.r, shoeX - i * 1.4f * ui, shoeY + i * 1.4f * ui, cw, 0, 0, "", 0);

        float dealerY = y + 15 * ui + ch / 2;
        handY = y + h - 26 * ui - ch / 2;
        middle(y + 15 * ui + ch, handY - ch / 2);
        if (!dealer.isEmpty()) {
            float half = row(dealer, kit.width / 2, dealerY, cw, 1);
            score(dealer, kit.width / 2 - half, dealerY, "DEALER", false, false);
        } else {
            for (int i = 0; i < 2; i++) for (float cy : new float[]{dealerY, handY}) {
                kit.r.sdf.border(kit.width / 2 + (i == 0 ? -cw - 3 * ui : 3 * ui), cy - ch / 2, cw, ch, cw * .12f, ui, 0x2EFFFFFF);
            }
        }
        for (int i = 0; i < hands.size(); i++) {
            float cx = kit.width / 2 + (hands.size() == 1 ? 0 : (i * 2 - 1) * w * .235f);
            boolean turn = running() && settled() && game().turn() == i;
            hand(i, cx, cw, ch, turn);
        }
        bar(kit.height - bar - 2 * ui, bar);
    }

    private void table(float x, float y, float w, float h) {
        float ui = kit.ui;
        kit.r.sdf.shadow(x, y + 4 * ui, w, h, 26 * ui, 14 * ui, 0x80000000);
        kit.r.sdf.roundedRect(x, y, w, h, 26 * ui, 0xFF6B4A22);
        kit.r.sdf.gradientBorder(x, y, w, h, 26 * ui, 1.4f * ui, 0xFFFFE3A0, 0xFF9C6A2B, 0xFFFFC94D, 0xFF7A5120);
        float in = 5 * ui;
        kit.r.sdf.gradientRoundedRect(x + in, y + in, w - in * 2, h - in * 2, 22 * ui, 0xFF14524A, 0xFF0B2E33, 0xFF0B2E33, 0xFF14524A);
        kit.r.sdf.shadow(x + w * .3f, y + h * .3f, w * .4f, h * .4f, h * .2f, h * .26f, 0x3D5FF0C4);
        kit.r.sdf.border(x + in + 5 * ui, y + in + 5 * ui, w - in * 2 - 10 * ui, h - in * 2 - 10 * ui, 18 * ui, .8f * ui, 0x40FFE3A0);
    }

    private void middle(float from, float to) {
        float ui = kit.ui, cy = (from + to) / 2;
        if (revealed && kit.time >= resultAt) {
            result(cy);
            return;
        }
        kit.big.centered("BLACKJACK PAYS 3 TO 2", kit.width / 2, cy - 12 * ui, 13 * ui, 0x80FFE3A0);
        kit.text.centered("Dealer stands on 17", kit.width / 2, cy + 5 * ui, 9 * ui, 0x80FFFFFF);
    }

    private void result(float cy) {
        float ui = kit.ui, cx = kit.width / 2, in = kit.still ? 1 : FrameClock.smoothStep(Math.clamp(sinceResult / .22f, 0, 1));
        int won = game().payout() - game().staked();
        var only = game().hands().size() == 1 ? game().hands().getFirst().result() : Blackjack.Result.NONE;
        String word = only == Blackjack.Result.BLACKJACK ? "BLACKJACK!" : won > 0 ? "YOU WIN" : won == 0 ? "PUSH" : only == Blackjack.Result.BUST ? "BUST" : "DEALER WINS";
        String amount = won > 0 ? "+" + BotUnlock.format(won) : won == 0 ? "Your bet comes back" : "-" + BotUnlock.format(-won);
        int color = won > 0 ? StarArt.GOLD : won == 0 ? 0xFFB9D7FF : BAD;
        float size = 19 * ui, small = 13 * ui, wordW = kit.big.measure(word, size).width(), amountW = kit.big.measure(amount, small).width();
        float w = wordW + amountW + 44 * ui, h = 30 * ui, x = cx - w / 2, y = cy - h / 2;
        try (var fade = kit.r.pushOpacity(in)) {
            StarArt.scaled(kit.r, cx, cy, .75f + .25f * in + (kit.still ? 0 : .10f * (float) Math.exp(-sinceResult * 7)), () -> {
                kit.r.sdf.shadow(x, y, w, h, h / 2, 14 * ui, ObservatoryPalette.alpha(color, .5f));
                kit.r.sdf.roundedRect(x, y, w, h, h / 2, 0xF20F0C1E);
                kit.r.sdf.border(x, y, w, h, h / 2, 1.3f * ui, color);
                kit.big.draw(word, x + 16 * ui, kit.big.topInBox(y, h, size), size, won > 0 ? 0xFFFFE9B0 : WHITE);
                kit.big.draw(amount, x + w - 16 * ui - amountW, kit.big.topInBox(y, h, small), small, color);
            });
        }
    }

    /** Draws a row of cards centred on {@code cx}; returns half its width. */
    private float row(List<Seen> cards, float cx, float cy, float cw, float alpha) {
        int count = 0;
        for (Seen seen : cards) if (kit.time >= seen.start) count++;
        float most = hands.size() > 1 && cards != dealer ? kit.width * .30f : kit.width * .46f;
        float step = count <= 1 ? 0 : Math.min(count == 2 ? cw + 6 * kit.ui : cw * .62f, (most - cw) / (count - 1));
        float left = cx - step * Math.max(0, count - 1) / 2;
        for (int i = 0; i < cards.size(); i++) {
            Seen seen = cards.get(i);
            if (kit.time < seen.start) continue;
            float goalX = left + step * i, goalY = cy;
            if (!seen.placed) {
                seen.placed = true;
                boolean there = kit.still || seen.start < 0;
                seen.x = there ? goalX : shoeX;
                seen.y = there ? goalY : shoeY;
            }
            if (!seen.heard) {
                seen.heard = true;
                StarAudio.play(Sound.CARD, .94 + .12 * StarArt.hash(seen.card.rank() * 7 + i), .7f);
            }
            if (!seen.turned && kit.time >= seen.flip) {
                seen.turned = true;
                if (cards == dealer && i == 1) StarAudio.play(Sound.CARD, 1.15, .6f);
            }
            seen.x = kit.still ? goalX : FrameClock.approach(seen.x, goalX, 15, kit.delta);
            seen.y = kit.still ? goalY : FrameClock.approach(seen.y, goalY, 15, kit.delta);
            float turn = kit.still ? kit.time >= seen.flip ? 1 : 0 : FrameClock.smoothStep(Math.clamp((kit.time - seen.flip) / .24f, 0, 1));
            float fly = Math.clamp((float) Math.hypot(seen.x - goalX, seen.y - goalY) / (120 * kit.ui), 0, 1);
            CardArt.card(kit.r, seen.x, seen.y, cw * (1 + .12f * (float) Math.sin(Math.PI * Math.min(1, turn))), turn, 26 * fly, seen.card.name(), seen.card.suit());
        }
        return step * Math.max(0, count - 1) / 2 + cw / 2;
    }

    private void hand(int i, float cx, float cw, float ch, boolean turn) {
        float ui = kit.ui;
        List<Seen> cards = hands.get(i);
        Blackjack.Hand hand = game().hands().get(i);
        float glow = kit.glow("hand" + i, turn && hands.size() > 1);
        float half = row(cards, cx, handY, cw, 1);
        if (glow > .01f) kit.r.sdf.border(cx - half - 5 * ui, handY - ch / 2 - 5 * ui, half * 2 + 10 * ui, ch + 10 * ui, 9 * ui, 1.6f * ui, ObservatoryPalette.alpha(StarArt.GOLD, glow));
        boolean shown = revealed && kit.time >= resultAt;
        score(cards, cx - half, handY, hands.size() == 1 ? "YOU" : i == 0 ? "HAND 1" : "HAND 2", shown && hand.result() == Blackjack.Result.BUST, turn);

        // The bet lies to the right of the cards.
        float bx = cx + half + 22 * ui;
        if (hand.doubled()) CardArt.chip(kit.r, bx + 3 * ui, handY - 9 * ui, 9.5f * ui, 0xFFD9264A, .5f);
        CardArt.chip(kit.r, bx, handY - 5 * ui, 9.5f * ui, 0xFF5A3FC0, 0);
        kit.bold.centered(BotUnlock.format(hand.bet()), bx, handY + 8 * ui, 9.5f * ui, 0xFFFFE9B0);

        if (!shown || hands.size() == 1) return;
        String word = switch (hand.result()) {
            case WON -> "WON";
            case PUSH -> "PUSH";
            case BUST -> "BUST";
            default -> "LOST";
        };
        int color = hand.result() == Blackjack.Result.WON ? GOOD : hand.result() == Blackjack.Result.PUSH ? 0xFFB9D7FF : BAD;
        float w = kit.bold.measure(word, 10 * ui).width() + 18 * ui, h = 16 * ui;
        kit.r.sdf.roundedRect(cx - w / 2, handY + ch / 2 - 8 * ui, w, h, h / 2, 0xF20F0C1E);
        kit.r.sdf.border(cx - w / 2, handY + ch / 2 - 8 * ui, w, h, h / 2, ui, color);
        kit.bold.centeredInBox(word, cx - w / 2, handY + ch / 2 - 8 * ui, w, h, 10 * ui, color);
    }

    /** Total of the cards that are face up, to the left of {@code cardsX}. */
    private void score(List<Seen> cards, float cardsX, float cy, String name, boolean bust, boolean turn) {
        List<Blackjack.Card> open = new ArrayList<>();
        for (Seen seen : cards) if (kit.time >= seen.flip + .1f) open.add(seen.card);
        if (open.isEmpty()) return;
        float ui = kit.ui, size = 24 * ui;
        int total = Blackjack.total(open);
        // While an ace can still count 1 or 11, both totals are possible.
        String text = Blackjack.soft(open) && total < 21 && turn ? (total - 10) + "/" + total : String.valueOf(total);
        float w = Math.max(size, kit.big.measure(text, 12 * ui).width() + 12 * ui), cx = cardsX - Math.max(24 * ui, w / 2 + 6 * ui);
        int color = total > 21 || bust ? BAD : total == 21 ? StarArt.GOLD : turn ? WHITE : 0x80FFFFFF;
        kit.bold.centered(name, cx, cy - 25 * ui, 7.5f * ui, 0xB3FFFFFF);
        kit.r.sdf.roundedRect(cx - w / 2, cy - size / 2, w, size, size / 2, 0xD90F0C1E);
        kit.r.sdf.border(cx - w / 2, cy - size / 2, w, size, size / 2, 1.2f * ui, color);
        kit.big.centeredInBox(text, cx - w / 2, cy - size / 2, w, size, 12 * ui, total > 21 ? BAD : WHITE);
    }

    private void bar(float y, float h) {
        float ui = kit.ui, bh = 32 * ui, by = y + (h - bh) / 2;
        if (running() || !revealed) {
            float bw = Math.min(104 * ui, (kit.width - 60 * ui) / 4), gap = 8 * ui, x = (kit.width - bw * 4 - gap * 3) / 2;
            boolean now = running() && settled();
            move("Hit", "H", Table.Move.HIT, x, by, bw, bh, 0xFF45D483, INK, now);
            move("Stand", "S", Table.Move.STAND, x + (bw + gap), by, bw, bh, 0xFFE5485D, WHITE, now);
            move("Double", "D", Table.Move.DOUBLE, x + (bw + gap) * 2, by, bw, bh, StarArt.GOLD, INK, now);
            move("Split", "P", Table.Move.SPLIT, x + (bw + gap) * 3, by, bw, bh, 0xFF7A5CF0, WHITE, now);
            return;
        }
        boolean can = kit.bet() > 0;
        float fw = 122 * ui, half = 150 * ui, dw = 140 * ui, gap = 9 * ui, x = (kit.width - fw - half - dw - gap * 2) / 2;
        kit.betField(x, by, fw, bh, can);
        kit.betButtons(x + fw + gap, by + 4 * ui, half, bh - 8 * ui, 5 * ui, true);
        kit.button("deal", x + fw + half + gap * 2, by, dw, bh, can ? "Deal" : "Not enough points", (can ? 13 : 10.5f) * ui, StarArt.GOLD, INK, can, this::deal);
    }

    private void move(String name, String key, Table.Move move, float x, float y, float w, float h, int fill, int ink, boolean now) {
        boolean can = now && Table.can(move);
        kit.button("move" + name, x, y, w, h, name, 12 * kit.ui, fill, ink, can, () -> play(move));
        if (can) kit.text.draw(key, x + w - 13 * kit.ui, y + 5 * kit.ui, 7.5f * kit.ui, ObservatoryPalette.alpha(ink, .6f));
    }
}
