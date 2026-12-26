package dev.saturnclient.renderer;

import dev.saturnclient.SaturnClient;

import net.minecraft.resources.Identifier;

/** Playing cards and chips of the Gamble menu. */
public final class CardArt {
    /** Height of a card for a width of 1. */
    public static final float RATIO = 1.4f;
    private static final Identifier[] SUITS = {SaturnClient.id("textures/gamble/spades.png"), SaturnClient.id("textures/gamble/hearts.png"),
            SaturnClient.id("textures/gamble/diamonds.png"), SaturnClient.id("textures/gamble/clubs.png")};
    private static final Identifier MARK = SaturnClient.id("icons/saturn-mark.png");
    private static final int WHITE = 0xFFFFFFFF, BLACK = 0xFF1B1830, RED = 0xFFD9264A;

    private CardArt() {
    }

    /**
     * A card centred on {@code cx, cy}.
     *
     * @param width full width
     * @param turn  0 shows the back, 1 the face; in between it turns over
     * @param tilt  degrees
     */
    public static void card(Renderer2D r, float cx, float cy, float width, float turn, float tilt, String rank, int suit) {
        float side = Math.abs((float) Math.cos(Math.clamp(turn, 0, 1) * Math.PI));
        if (side < .02f) return;
        var pose = r.graphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(cx, cy);
            pose.rotate((float) Math.toRadians(tilt));
            pose.scale(side, 1);
            if (turn < .5f) back(r, width);
            else face(r, width, rank, suit);
        } finally {
            pose.popMatrix();
        }
    }

    private static void plate(Renderer2D r, float w, float h, int top, int bottom, int edge) {
        float radius = w * .12f;
        r.sdf.shadow(-w / 2, -h / 2 + w * .05f, w, h, radius, w * .13f, 0x8C000000);
        r.sdf.gradientRoundedRect(-w / 2, -h / 2, w, h, radius, top, bottom, bottom, top);
        r.sdf.border(-w / 2, -h / 2, w, h, radius, Math.max(.4f, w * .018f), edge);
    }

    private static void face(Renderer2D r, float w, String rank, int suit) {
        float h = w * RATIO;
        int ink = suit == 1 || suit == 2 ? RED : BLACK;
        plate(r, w, h, 0xFFFFFFFF, 0xFFE6E4F2, 0x4D17131F);
        boolean picture = "J".equals(rank) || "Q".equals(rank) || "K".equals(rank);
        corner(r, w, h, rank, suit, ink);
        var pose = r.graphics().pose();
        pose.pushMatrix();
        try {
            pose.rotate((float) Math.PI);
            corner(r, w, h, rank, suit, ink);
        } finally {
            pose.popMatrix();
        }
        if (!picture) {
            float size = w * ("A".equals(rank) ? .56f : .44f);
            r.textures.image(SUITS[suit], -size / 2, -size / 2, size, size, ink);
            return;
        }
        float iw = w * .50f, ih = h * .60f;
        r.sdf.gradientRoundedRect(-iw / 2, -ih / 2, iw, ih, w * .07f, ObservatoryPalette.alpha(ink, .92f), ObservatoryPalette.shade(ink, .55f),
                ObservatoryPalette.alpha(ink, .92f), ObservatoryPalette.shade(ink, .55f));
        r.sdf.border(-iw / 2 + w * .03f, -ih / 2 + w * .03f, iw - w * .06f, ih - w * .06f, w * .05f, Math.max(.3f, w * .014f), 0xCCFFC94D);
        r.text.withFont(TextRenderer.Font.HITMARKER).centeredInBox(rank, -iw / 2, -ih * .36f, iw, ih * .5f, w * .40f, 0xFFFFE3A0);
        float small = w * .17f;
        r.textures.image(SUITS[suit], -small / 2, ih * .20f, small, small, 0xFFFFE3A0);
    }

    private static void corner(Renderer2D r, float w, float h, String rank, int suit, int ink) {
        TextRenderer bold = r.text.withFont(TextRenderer.Font.HITMARKER);
        float size = w * .235f, box = w * .27f, x = -w / 2 + w * .035f, y = -h / 2 + w * .06f, small = w * .145f;
        if (rank.length() > 1) size *= .86f;
        bold.centeredInBox(rank, x, y, box, size, rank.length() > 1 ? size * .8f : size, ink);
        r.textures.image(SUITS[suit], x + (box - small) / 2, y + w * .245f, small, small, ink);
    }

    private static void back(Renderer2D r, float w) {
        float h = w * RATIO, in = w * .07f;
        plate(r, w, h, 0xFF5A3FC0, 0xFF241556, 0xB3FFE9B0);
        r.sdf.border(-w / 2 + in, -h / 2 + in, w - in * 2, h - in * 2, w * .07f, Math.max(.3f, w * .016f), 0x99FFC94D);
        for (int i = 0; i < 12; i++) {
            StarArt.star(r, (StarArt.hash(i * 3 + 1) - .5f) * w * .72f, (StarArt.hash(i * 3 + 2) - .5f) * h * .78f, w * (.03f + .035f * StarArt.hash(i)), 0, 0x66FFFFFF);
        }
        float mark = w * .58f;
        r.textures.image(MARK, -mark / 2, -mark / 2, mark, mark, WHITE);
    }

    /** A chip seen from above. */
    public static void chip(Renderer2D r, float cx, float cy, float radius, int color, float turn) {
        r.sdf.shadow(cx - radius * .9f, cy - radius * .8f, radius * 1.8f, radius * 1.8f, radius * .9f, radius * .4f, 0x99000000);
        r.sdf.circle(cx, cy, radius, color);
        for (int i = 0; i < 6; i++) {
            double angle = turn + i * Math.PI / 3;
            float dx = (float) Math.cos(angle), dy = (float) Math.sin(angle);
            r.sdf.roundLine(cx + dx * radius * .80f, cy + dy * radius * .80f, cx + dx * radius * .90f, cy + dy * radius * .90f, radius * .24f, 0xE6FFFFFF);
        }
        r.sdf.circle(cx, cy, radius * .66f, ObservatoryPalette.shade(color, .72f));
        r.sdf.border(cx - radius * .66f, cy - radius * .66f, radius * 1.32f, radius * 1.32f, radius * .66f, Math.max(.3f, radius * .06f), 0x80FFFFFF);
        StarArt.star(r, cx, cy, radius * .42f, 0, 0xFFFFE9B0);
    }

    /** A die showing {@code pips} (1 to 6) in {@code ink}. */
    public static void die(Renderer2D r, float cx, float cy, float size, int pips, float tilt, int color, int ink) {
        var pose = r.graphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(cx, cy);
            pose.rotate((float) Math.toRadians(tilt));
            r.sdf.roundedRect(-size / 2, -size / 2, size, size, size * .22f, color);
            float d = size * .25f, dot = size * .095f;
            if (pips % 2 == 1) r.sdf.circle(0, 0, dot, ink);
            if (pips > 1) {
                r.sdf.circle(-d, -d, dot, ink);
                r.sdf.circle(d, d, dot, ink);
            }
            if (pips > 3) {
                r.sdf.circle(d, -d, dot, ink);
                r.sdf.circle(-d, d, dot, ink);
            }
            if (pips == 6) {
                r.sdf.circle(-d, 0, dot, ink);
                r.sdf.circle(d, 0, dot, ink);
            }
        } finally {
            pose.popMatrix();
        }
    }
}
