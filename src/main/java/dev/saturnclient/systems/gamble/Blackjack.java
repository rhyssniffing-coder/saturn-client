package dev.saturnclient.systems.gamble;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Rules of Blackjack: six fresh decks every round, the dealer stands on every 17 and looks for a blackjack before the
 * player moves, a blackjack pays 3 to 2, any first two cards can be doubled, and a pair can be split once (split aces
 * get one card each). The caller books the bets; {@link #payout()} is what the player gets back at the end.
 */
public final class Blackjack {
    private static final int DECKS = 6;

    public enum State { READY, PLAYING, OVER }

    public enum Result { NONE, LOST, BUST, PUSH, WON, BLACKJACK }

    /** @param rank 1 (ace) to 13 (king)
     *  @param suit 0 spades, 1 hearts, 2 diamonds, 3 clubs */
    public record Card(int rank, int suit) {
        public int value() {
            return Math.min(rank, 10);
        }

        public String name() {
            return switch (rank) {
                case 1 -> "A";
                case 11 -> "J";
                case 12 -> "Q";
                case 13 -> "K";
                default -> String.valueOf(rank);
            };
        }

        public boolean red() {
            return suit == 1 || suit == 2;
        }
    }

    public static final class Hand {
        private final List<Card> cards = new ArrayList<>();
        private int bet;
        private boolean done;
        private boolean doubled;
        private Result result = Result.NONE;

        public List<Card> cards() {
            return java.util.Collections.unmodifiableList(cards);
        }

        public int bet() {
            return bet;
        }

        public boolean doubled() {
            return doubled;
        }

        public Result result() {
            return result;
        }

        public int total() {
            return Blackjack.total(cards);
        }

        public boolean soft() {
            return Blackjack.soft(cards);
        }
    }

    private final RandomGenerator random;
    private final List<Card> shoe = new ArrayList<>();
    private final List<Hand> hands = new ArrayList<>();
    private final List<Card> dealer = new ArrayList<>();
    private State state = State.READY;
    private int turn;
    private int payout;
    private boolean holeShown;

    public Blackjack(RandomGenerator random) {
        this.random = random;
    }

    /** Best total: an ace counts 11 as long as that does not go over 21. */
    public static int total(List<Card> cards) {
        int total = 0;
        boolean ace = false;
        for (Card card : cards) {
            total += card.value();
            ace |= card.rank() == 1;
        }
        return ace && total <= 11 ? total + 10 : total;
    }

    /** True when an ace counts 11. */
    public static boolean soft(List<Card> cards) {
        int total = 0;
        boolean ace = false;
        for (Card card : cards) {
            total += card.value();
            ace |= card.rank() == 1;
        }
        return ace && total <= 11;
    }

    private static boolean natural(List<Card> cards) {
        return cards.size() == 2 && total(cards) == 21;
    }

    private Card draw() {
        // Taking a random card from what is left is the same as shuffling first.
        int at = random.nextInt(shoe.size());
        Card card = shoe.get(at);
        shoe.set(at, shoe.getLast());
        shoe.removeLast();
        return card;
    }

    public void deal(int bet) {
        if (state == State.PLAYING) throw new IllegalStateException("A round is running");
        if (bet <= 0) throw new IllegalArgumentException("bet " + bet);
        shoe.clear();
        for (int deck = 0; deck < DECKS; deck++) {
            for (int suit = 0; suit < 4; suit++) for (int rank = 1; rank <= 13; rank++) shoe.add(new Card(rank, suit));
        }
        hands.clear();
        dealer.clear();
        turn = payout = 0;
        holeShown = false;
        Hand hand = new Hand();
        hand.bet = bet;
        hands.add(hand);
        hand.cards.add(draw());
        dealer.add(draw());
        hand.cards.add(draw());
        dealer.add(draw());
        begin();
    }

    /** Ends the round at once when somebody was dealt a blackjack. */
    private void begin() {
        state = State.PLAYING;
        Hand hand = hands.getFirst();
        boolean player = natural(hand.cards), house = natural(dealer);
        if (!player && !house) return;
        hand.done = true;
        hand.result = player && house ? Result.PUSH : player ? Result.BLACKJACK : Result.LOST;
        finish();
    }

    /** The hand that is being played, or null. */
    public Hand current() {
        return state == State.PLAYING ? hands.get(turn) : null;
    }

    public int turn() {
        return turn;
    }

    public boolean canDouble() {
        Hand hand = current();
        return hand != null && hand.cards.size() == 2;
    }

    public boolean canSplit() {
        Hand hand = current();
        return hand != null && hands.size() == 1 && hand.cards.size() == 2 && hand.cards.get(0).value() == hand.cards.get(1).value();
    }

    public void hit() {
        Hand hand = playing();
        hand.cards.add(draw());
        if (hand.total() >= 21) hand.done = true;
        next();
    }

    public void stand() {
        playing().done = true;
        next();
    }

    /** One more card for twice the bet. The caller takes {@code hand.bet()} from the player first. */
    public void doubleDown() {
        if (!canDouble()) throw new IllegalStateException("Cannot double");
        Hand hand = playing();
        hand.bet *= 2;
        hand.doubled = true;
        hand.cards.add(draw());
        hand.done = true;
        next();
    }

    /** Makes two hands of a pair. The caller takes {@code hand.bet()} from the player first. */
    public void split() {
        if (!canSplit()) throw new IllegalStateException("Cannot split");
        Hand first = playing(), second = new Hand();
        boolean aces = first.cards.getFirst().rank() == 1;
        second.bet = first.bet;
        second.cards.add(first.cards.removeLast());
        hands.add(second);
        for (Hand hand : hands) {
            hand.cards.add(draw());
            if (aces || hand.total() == 21) hand.done = true;
        }
        next();
    }

    private Hand playing() {
        Hand hand = current();
        if (hand == null) throw new IllegalStateException("No round is running");
        return hand;
    }

    private void next() {
        while (turn < hands.size() && hands.get(turn).done) turn++;
        if (turn < hands.size()) return;
        turn = hands.size() - 1;
        boolean alive = false;
        for (Hand hand : hands) alive |= hand.total() <= 21;
        if (alive) while (total(dealer) < 17) dealer.add(draw());
        int house = total(dealer);
        for (Hand hand : hands) {
            int total = hand.total();
            hand.result = total > 21 ? Result.BUST : house > 21 || total > house ? Result.WON : total == house ? Result.PUSH : Result.LOST;
        }
        finish();
    }

    private void finish() {
        holeShown = true;
        for (Hand hand : hands) payout += paid(hand);
        state = State.OVER;
    }

    private static int paid(Hand hand) {
        return switch (hand.result) {
            case BLACKJACK -> hand.bet + hand.bet * 3 / 2;
            case WON -> hand.bet * 2;
            case PUSH -> hand.bet;
            default -> 0;
        };
    }

    public State state() {
        return state;
    }

    public List<Hand> hands() {
        return java.util.Collections.unmodifiableList(hands);
    }

    public List<Card> dealer() {
        return java.util.Collections.unmodifiableList(dealer);
    }

    /** True once the dealer's second card is face up. */
    public boolean holeShown() {
        return holeShown;
    }

    public int payout() {
        return payout;
    }

    /** Everything the player has put in this round. */
    public int staked() {
        int sum = 0;
        for (Hand hand : hands) sum += hand.bet;
        return sum;
    }
}
