package dev.saturnclient.systems.utility;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Bounded A* for bots that may dig and place blocks on their way. Costs are roughly in game ticks. Knows nothing about
 * Minecraft, so it can be tested on its own.
 */
final class WorkPath {
    static final double NO = Double.POSITIVE_INFINITY;
    private static final double WALK = 4.5;
    private static final double DIAGONAL = WALK * Math.sqrt(2);
    private static final double CLIMB = 3;
    private static final double DROP = 1.5;
    private static final double PILLAR = 9;
    private static final double SWIM = 5;
    private static final double LADDER = 7;
    private static final double MAX_RISE = 1.2;
    private static final int MAX_DROP = 3;

    record Cell(int x, int y, int z) {
        Cell up(int by) {
            return new Cell(x, y + by, z);
        }
    }

    interface Terrain {
        /** Ticks until a body part fits here: 0 when it already does, more when it has to be dug or opened, or {@link #NO}. */
        double clear(int x, int y, int z);

        /** Height of the top of this block for standing on it, 0..1, or -1 when it cannot be stood on. */
        double floor(int x, int y, int z);

        boolean water(int x, int y, int z);

        boolean ladder(int x, int y, int z);

        default boolean farmland(int x, int y, int z) {
            return false;
        }

        /** Ticks to put a block here as a floor, or {@link #NO}. */
        double place(int x, int y, int z);
    }

    interface Goal {
        boolean reached(Cell cell);

        /** Estimated ticks that are left from here. */
        double estimate(Cell cell);
    }

    /** {@code complete} is false when the path only leads to the closest point that was found. */
    record Route(List<Cell> cells, boolean complete) {
    }

    private static final class Node {
        final Cell cell;
        Node parent;
        double cost = NO;
        boolean closed;

        Node(Cell cell) {
            this.cell = cell;
        }
    }

    private record Entry(Node node, double score) {
    }

    private final Terrain terrain;
    private final Goal goal;
    private final Map<Cell, Node> nodes = new HashMap<>();
    private final PriorityQueue<Entry> queue = new PriorityQueue<>((a, b) -> Double.compare(a.score(), b.score()));

    private WorkPath(Terrain terrain, Goal goal) {
        this.terrain = terrain;
        this.goal = goal;
    }

    static Route find(Terrain terrain, Cell start, Goal goal, int limit) {
        return new WorkPath(terrain, goal).search(start, limit);
    }

    private Route search(Cell start, int limit) {
        Node first = new Node(start);
        first.cost = 0;
        nodes.put(start, first);
        double least = goal.estimate(start);
        Node best = first;
        queue.add(new Entry(first, least));
        boolean complete = false;
        for (int visited = 0; visited < limit && !queue.isEmpty(); ) {
            Node node = queue.poll().node();
            if (node.closed) continue;
            node.closed = true;
            visited++;
            if (goal.reached(node.cell)) {
                best = node;
                complete = true;
                break;
            }
            double left = goal.estimate(node.cell);
            if (left < least) {
                least = left;
                best = node;
            }
            expand(node);
        }
        var path = new ArrayDeque<Cell>();
        for (Node node = best; node.parent != null; node = node.parent) path.addFirst(node.cell);
        return new Route(new ArrayList<>(path), complete);
    }

    private void expand(Node node) {
        Cell c = node.cell;
        for (int side = 0; side < 4; side++) {
            int dx = side == 0 ? 1 : side == 1 ? -1 : 0;
            int dz = side == 2 ? 1 : side == 3 ? -1 : 0;
            flat(node, dx, dz);
            up(node, dx, dz);
            down(node, dx, dz);
        }
        for (int dx = -1; dx <= 1; dx += 2) for (int dz = -1; dz <= 1; dz += 2) diagonal(node, dx, dz);
        boolean wet = terrain.water(c.x, c.y, c.z);
        // Straight down: dig the floor away, sink, or climb down.
        double below = terrain.clear(c.x, c.y - 1, c.z);
        if (below < NO) {
            if (terrain.water(c.x, c.y - 1, c.z)) add(node, c.up(-1), SWIM + below);
            else if (terrain.ladder(c.x, c.y - 1, c.z)) add(node, c.up(-1), LADDER + below);
            else if (terrain.floor(c.x, c.y - 2, c.z) >= 0) add(node, c.up(-1), below + DROP + 2);
        }
        double above = terrain.clear(c.x, c.y + 2, c.z);
        if (above < NO) {
            if (wet) add(node, c.up(1), SWIM + above);
            else if (terrain.ladder(c.x, c.y, c.z)) add(node, c.up(1), LADDER + above);
            else if (terrain.floor(c.x, c.y - 1, c.z) > .9) {
                double place = terrain.place(c.x, c.y, c.z);
                if (place < NO) add(node, c.up(1), above + place + PILLAR);
            }
        }
    }

    private void flat(Node node, int dx, int dz) {
        Cell c = node.cell;
        int x = c.x + dx, z = c.z + dz;
        double cost = body(x, c.y, z);
        if (cost == NO) return;
        double floor = terrain.floor(x, c.y - 1, z);
        if (floor >= 0) {
            if (floor - height(c) <= MAX_RISE) add(node, new Cell(x, c.y, z), cost + WALK);
        } else if (terrain.water(x, c.y, z) || terrain.ladder(x, c.y, z) || terrain.water(x, c.y - 1, z)) {
            add(node, new Cell(x, c.y, z), cost + WALK + SWIM);
        } else if (cost == 0 && terrain.floor(c.x, c.y - 1, c.z) >= 0) {
            double place = terrain.place(x, c.y - 1, z);
            if (place < NO) add(node, new Cell(x, c.y, z), place + WALK * 2);
        }
    }

    private void up(Node node, int dx, int dz) {
        Cell c = node.cell;
        int x = c.x + dx, z = c.z + dz;
        double floor = terrain.floor(x, c.y, z);
        if (floor < 0 || 1 + floor - height(c) > MAX_RISE) return;
        double head = terrain.clear(c.x, c.y + 2, c.z);
        if (head == NO) return;
        double cost = body(x, c.y + 1, z);
        if (cost < NO) add(node, new Cell(x, c.y + 1, z), head + cost + WALK + CLIMB);
    }

    private void down(Node node, int dx, int dz) {
        Cell c = node.cell;
        int x = c.x + dx, z = c.z + dz;
        double cost = body(x, c.y, z);
        if (cost == NO) return;
        for (int drop = 1; drop <= MAX_DROP; drop++) {
            int y = c.y - drop;
            double here = terrain.clear(x, y, z);
            // Only the first block of a stair is dug; deeper drops have to be open already.
            if (here == NO || here > 0 && drop > 1) return;
            cost += here;
            if (terrain.floor(x, y - 1, z) >= 0 || terrain.water(x, y, z) || terrain.ladder(x, y, z)) {
                // Falling onto farmland tramples what grows there.
                add(node, new Cell(x, y, z), cost + WALK + drop * DROP + (terrain.farmland(x, y - 1, z) ? 80 : 0));
                return;
            }
        }
    }

    private void diagonal(Node node, int dx, int dz) {
        Cell c = node.cell;
        int x = c.x + dx, z = c.z + dz;
        if (body(x, c.y, z) != 0 || body(x, c.y, c.z) != 0 || body(c.x, c.y, z) != 0) return;
        double floor = terrain.floor(x, c.y - 1, z);
        if (floor < 0 || Math.abs(floor - height(c)) > .6) return;
        // Cutting a corner over a hole or into water is not worth it.
        if (terrain.floor(x, c.y - 1, c.z) < 0 && terrain.floor(c.x, c.y - 1, z) < 0) return;
        add(node, new Cell(x, c.y, z), DIAGONAL);
    }

    private double height(Cell cell) {
        double floor = terrain.floor(cell.x, cell.y - 1, cell.z);
        return floor < 0 ? 1 : floor;
    }

    private double body(int x, int y, int z) {
        double feet = terrain.clear(x, y, z);
        return feet == NO ? NO : feet + terrain.clear(x, y + 1, z);
    }

    private void add(Node from, Cell to, double cost) {
        Node next = nodes.computeIfAbsent(to, Node::new);
        double total = from.cost + cost;
        if (next.closed || total >= next.cost) return;
        next.cost = total;
        next.parent = from;
        queue.add(new Entry(next, total + goal.estimate(to)));
    }

    /** A little above the cheapest possible walk, so searches run straight at the goal and stay short. */
    static double estimate(double dx, double dy, double dz) {
        double x = Math.abs(dx), z = Math.abs(dz);
        double flat = Math.max(x, z) + (Math.sqrt(2) - 1) * Math.min(x, z);
        return (flat * WALK + Math.abs(dy) * 6) * 1.25;
    }
}
