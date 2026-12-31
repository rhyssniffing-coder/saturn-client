package dev.saturnclient.systems.kits;

import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Works out which carried stack goes where, and the clicks that take it there. */
final class KitPlan {
    /** Points for a full stack. Less than any difference in kind, so the right potion wins over the bigger stack. */
    private static final float FULL = .8f;
    /** Points for already lying there, so equal stacks are not moved around. */
    private static final float SETTLED = .1f;

    /** Pressing the key of a hotbar slot, or of the offhand, over another slot: the two trade places. */
    record Click(int slot, int key) {
    }

    private record Pair(int target, int source, float score) {
    }

    private KitPlan() {
    }

    /** For each slot the slot its stack has to come from, or -1 to leave it. The hotbar and offhand choose first. */
    static int[] sources(ItemStack[] have, List<KitItem> want, boolean backpack) {
        var sources = new int[KitLayout.SIZE];
        Arrays.fill(sources, -1);
        var taken = new boolean[KitLayout.SIZE];
        choose(have, want, sources, taken, true);
        if (backpack) choose(have, want, sources, taken, false);
        return sources;
    }

    private static boolean quick(int slot) {
        return slot < KitLayout.HOTBAR || slot == KitLayout.OFFHAND;
    }

    private static void choose(ItemStack[] have, List<KitItem> want, int[] sources, boolean[] taken, boolean quick) {
        var carried = new KitItem[have.length];
        for (int i = 0; i < have.length; i++) carried[i] = KitItem.of(have[i]);
        var pairs = new ArrayList<Pair>();
        for (int target = 0; target < want.size(); target++) {
            if (want.get(target) == null || quick(target) != quick) continue;
            for (int source = 0; source < have.length; source++) {
                if (carried[source] == null || taken[source]) continue;
                int score = want.get(target).score(carried[source]);
                if (score == KitItem.NONE) continue;
                float full = FULL * have[source].getCount() / have[source].getMaxStackSize();
                pairs.add(new Pair(target, source, score + full + (source == target ? SETTLED : 0)));
            }
        }
        pairs.sort(Comparator.comparingDouble(Pair::score).reversed().thenComparingInt(Pair::target));
        for (Pair pair : pairs) {
            if (sources[pair.target()] >= 0 || taken[pair.source()]) continue;
            sources[pair.target()] = pair.source();
            taken[pair.source()] = true;
        }
    }

    /** How the stack in {@code source} gets to {@code target}. */
    static List<Click> clicks(int source, int target) {
        if (quick(target)) return List.of(new Click(source, target));
        if (quick(source)) return List.of(new Click(target, source));
        // Two backpack slots only trade places through a hotbar slot, which gets its own stack back at the end.
        int through = KitLayout.HOTBAR - 1;
        return List.of(new Click(source, through), new Click(target, through), new Click(source, through));
    }
}
