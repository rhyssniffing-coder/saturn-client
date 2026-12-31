package dev.saturnclient.systems.fights;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Finds the moment a fight was lost: the three seconds that cost the most health. */
final class LosingMoment {
    private static final int WINDOW = 60;

    private record Loss(int tick, float health, String cause) {
    }

    /** {@code tick} is when it began. */
    record Moment(int tick, String cause, float health) {
    }

    private final List<Loss> losses = new ArrayList<>();

    void clear() {
        losses.clear();
    }

    void lost(int tick, float health, String damageType) {
        losses.add(new Loss(tick, health, damageType));
    }

    /** The worst moment, or null when no health was lost. Of two equal ones the later one counts. */
    Moment worst() {
        int bestFrom = -1, bestTo = -1;
        float best = 0, sum = 0;
        for (int from = 0, to = 0; to < losses.size(); to++) {
            sum += losses.get(to).health();
            while (losses.get(to).tick() - losses.get(from).tick() > WINDOW) sum -= losses.get(from++).health();
            if (sum >= best) {
                best = sum;
                bestFrom = from;
                bestTo = to;
            }
        }
        if (bestFrom < 0) return null;
        var part = losses.subList(bestFrom, bestTo + 1);
        Map<String, Float> causes = new HashMap<>();
        for (Loss loss : part) causes.merge(loss.cause(), loss.health(), Float::sum);
        String main = causes.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
        int count = (int) part.stream().filter(loss -> loss.cause().equals(main)).count();
        return new Moment(part.getFirst().tick(), words(main, count), best);
    }

    private static String words(String type, int count) {
        return switch (type) {
            case "player_attack", "mob_attack", "generic" -> count > 1 ? count + "-hit combo" : "Single hit";
            case "mace_smash" -> count > 1 ? count + " mace smashes" : "Mace smash";
            case "spear" -> count > 1 ? count + " spear hits" : "Spear hit";
            case "arrow" -> count > 1 ? count + " arrows" : "Arrow";
            case "explosion", "player_explosion", "bad_respawn_point" -> count > 1 ? count + " explosions" : "Explosion";
            case "fall" -> "Fall damage";
            case "fly_into_wall" -> "Flew into a wall";
            case "in_fire", "on_fire", "lava", "hot_floor" -> "Fire";
            case "magic", "indirect_magic" -> "Harming potion";
            case "out_of_world" -> "The void";
            case "" -> "Unknown damage";
            default -> {
                String text = type.replace('_', ' ');
                yield text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1);
            }
        };
    }
}
