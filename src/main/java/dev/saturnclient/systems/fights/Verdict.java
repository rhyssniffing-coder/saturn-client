package dev.saturnclient.systems.fights;

import java.util.Locale;
import java.util.regex.Pattern;

/** Reads from a title or chat line of a server who won. Only the words count, never what a line looks like. */
final class Verdict {
    private static final Pattern WON = Pattern.compile("\\b(victory|you won|you win|you are the winner|you (have )?(killed|defeated|beat|eliminated))\\b");
    private static final Pattern LOST = Pattern.compile("\\b(defeat|defeated|you lost|you lose|you died|game over)\\b");
    private static final Pattern BEAT = Pattern.compile("\\b(killed|slew|defeated|beat|eliminated|won against)\\b");
    private static final Pattern YOU_BEAT = Pattern.compile("\\byou (have )?(killed|slew|defeated|beat|eliminated)\\W+$");
    private static final Pattern YOU_FELL = Pattern.compile("\\byou (were|have been|got) .*\\bby\\W+$");
    private static final Pattern WINS = Pattern.compile("^\\W*(has |have )?(won|wins)\\b");
    /** Many duel servers write in small capitals. */
    private static final String SMALL = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ";

    private Verdict() {
    }

    /** True when the player won, false when they lost, null when the title does not say. */
    static Boolean title(String text, String own, String enemy) {
        Boolean named = chat(text, own, enemy);
        if (named != null) return named;
        String line = plain(text);
        if (WON.matcher(line).find()) return true;
        return LOST.matcher(line).find() ? false : null;
    }

    /** Chat lines count only when they name somebody, because everybody can write there. */
    static Boolean chat(String text, String own, String enemy) {
        String line = plain(text), me = plain(own), them = plain(enemy);
        int mine = name(line, me, 0), theirs = name(line, them, 0);
        int winner = line.indexOf("winner");
        if (winner >= 0) {
            int meAfter = name(line, me, winner), themAfter = name(line, them, winner);
            if (meAfter >= 0 || themAfter >= 0) return themAfter < 0 || meAfter >= 0 && meAfter < themAfter;
        }
        if (mine >= 0 && theirs >= 0) {
            boolean first = mine < theirs;
            String between = first ? line.substring(mine + me.length(), theirs) : line.substring(theirs + them.length(), mine);
            // "Ann was slain by Ben" names the loser first, "Ben killed Ann" the winner.
            if (between.contains(" by ")) return !first;
            if (BEAT.matcher(between).find()) return first;
        }
        if (theirs >= 0 && YOU_BEAT.matcher(line.substring(0, theirs)).find()) return true;
        if (theirs >= 0 && YOU_FELL.matcher(line.substring(0, theirs)).find()) return false;
        if (mine >= 0 && WINS.matcher(line.substring(mine + me.length())).find()) return true;
        if (theirs >= 0 && WINS.matcher(line.substring(theirs + them.length())).find()) return false;
        return null;
    }

    /** Where a whole name stands in the line, or -1. "Ben" is not in "Benny". */
    private static int name(String line, String name, int from) {
        if (name.isEmpty()) return -1;
        for (int at = line.indexOf(name, from); at >= 0; at = line.indexOf(name, at + 1)) {
            int end = at + name.length();
            if ((at == 0 || !letter(line.charAt(at - 1))) && (end == line.length() || !letter(line.charAt(end)))) return at;
        }
        return -1;
    }

    private static boolean letter(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private static String plain(String text) {
        var plain = new StringBuilder();
        String line = text.replaceAll("\u00a7.", "").toLowerCase(Locale.ROOT);
        for (int i = 0; i < line.length(); i++) {
            int small = SMALL.indexOf(line.charAt(i));
            plain.append(small >= 0 ? (char) ('a' + small) : line.charAt(i));
        }
        return plain.toString();
    }
}
