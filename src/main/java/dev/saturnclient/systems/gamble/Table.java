package dev.saturnclient.systems.gamble;

import dev.saturnclient.systems.stars.BotUnlock;
import dev.saturnclient.systems.stars.StarBank;

import java.security.SecureRandom;
import java.util.List;

/**
 * The two games and the points that go into them. A bet leaves the bank, and is written to disk, before the first card
 * or tile, so closing the game never gives a lost bet back. Rounds stay open while Minecraft runs, whatever screen is on.
 */
public final class Table {
    public static final int LEAST_BET = 10, MOST_BET = 100_000, MOST_WIN = 1_000_000;

    public static final Mines MINES = new Mines(new SecureRandom());
    public static final Blackjack BLACKJACK = new Blackjack(new SecureRandom());

    private Table() {
    }

    /** The highest bet possible now, 0 when there are not enough points for any. */
    public static int mostBet() {
        int points = StarBank.points();
        return points < LEAST_BET ? 0 : Math.min(points, MOST_BET);
    }

    public static boolean startMines(int bet, int mines) {
        if (MINES.state() == Mines.State.PLAYING || bet < LEAST_BET || bet > mostBet() || !StarBank.stake(bet, true)) return false;
        MINES.start(bet, mines);
        return true;
    }

    /** Opens a tile and pays when that ended the round. Null when nothing happened, otherwise the bots a win unlocked. */
    public static List<BotUnlock> openTile(int tile) {
        if (!MINES.open(tile)) return null;
        return MINES.state() == Mines.State.WON ? StarBank.pay(MINES.payout(), MINES.payout() - MINES.bet()) : List.of();
    }

    public static List<BotUnlock> cashOut() {
        return MINES.cashOut() ? StarBank.pay(MINES.payout(), MINES.payout() - MINES.bet()) : null;
    }

    public static boolean deal(int bet) {
        if (BLACKJACK.state() == Blackjack.State.PLAYING || bet < LEAST_BET || bet > mostBet() || !StarBank.stake(bet, true)) return false;
        BLACKJACK.deal(bet);
        return true;
    }

    public enum Move { HIT, STAND, DOUBLE, SPLIT }

    public static boolean can(Move move) {
        Blackjack.Hand hand = BLACKJACK.current();
        if (hand == null) return false;
        return switch (move) {
            case HIT, STAND -> true;
            case DOUBLE -> BLACKJACK.canDouble() && StarBank.points() >= hand.bet();
            case SPLIT -> BLACKJACK.canSplit() && StarBank.points() >= hand.bet();
        };
    }

    public static boolean play(Move move) {
        if (!can(move)) return false;
        if ((move == Move.DOUBLE || move == Move.SPLIT) && !StarBank.stake(BLACKJACK.current().bet(), false)) return false;
        switch (move) {
            case HIT -> BLACKJACK.hit();
            case STAND -> BLACKJACK.stand();
            case DOUBLE -> BLACKJACK.doubleDown();
            case SPLIT -> BLACKJACK.split();
        }
        return true;
    }

    /** Pays a round of Blackjack that has just ended; call it once. */
    public static List<BotUnlock> settle() {
        return StarBank.pay(BLACKJACK.payout(), BLACKJACK.payout() - BLACKJACK.staked());
    }
}
