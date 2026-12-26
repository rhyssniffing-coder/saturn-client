package dev.saturnclient.systems.bots;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/** Bounded A* over standable cells. Knows nothing about Minecraft, so it can be tested on its own. */
final class PathFinder {
    private static final double DIAGONAL = Math.sqrt(2);
    private static final double CLIMB_COST = 1;
    private static final double DROP_COST = 0.4;
    private static final double SWIM_COST = 1.5;

    record Cell(int x, int y, int z) {
    }

    interface Terrain {
        /** A body part fits here without touching a block or anything harmful. */
        boolean open(int x, int y, int z);

        /** The top of this block can be stood on safely. */
        boolean support(int x, int y, int z);

        boolean swim(int x, int y, int z);
    }

    private static final class Node {
        final Cell cell;
        Node parent;
        double cost = Double.POSITIVE_INFINITY;
        boolean closed;

        Node(Cell cell) {
            this.cell = cell;
        }
    }

    private record Entry(Node node, double score) {
    }

    private PathFinder() {
    }

    static boolean standable(Terrain terrain, int x, int y, int z) {
        return terrain.open(x, y, z) && terrain.open(x, y + 1, z)
                && (terrain.support(x, y - 1, z) || terrain.swim(x, y, z));
    }

    record Reach(Cell cell, double cost) {
    }

    /** Every cell that can be walked to, nearest first, until {@code limit} cells were looked at. */
    static List<Reach> reach(Terrain terrain, Cell start, int maxDrop, int limit) {
        Map<Cell, Node> nodes = new HashMap<>();
        var queue = new PriorityQueue<Entry>((a, b) -> Double.compare(a.score(), b.score()));
        Node first = new Node(start);
        first.cost = 0;
        nodes.put(start, first);
        queue.add(new Entry(first, 0));
        List<Reach> reached = new ArrayList<>();
        while (reached.size() < limit && !queue.isEmpty()) {
            Node node = queue.poll().node();
            if (node.closed) continue;
            node.closed = true;
            reached.add(new Reach(node.cell, node.cost));
            expandAll(terrain, nodes, queue, node, null, maxDrop);
        }
        return reached;
    }

    /** Cells to walk after {@code start}; ends at the closest reachable cell when the goal is out of reach. */
    static List<Cell> find(Terrain terrain, Cell start, Cell goal, int maxDrop, int limit) {
        Map<Cell, Node> nodes = new HashMap<>();
        var queue = new PriorityQueue<Entry>((a, b) -> Double.compare(a.score(), b.score()));
        Node first = new Node(start);
        first.cost = 0;
        nodes.put(start, first);
        double bestDistance = distance(start, goal);
        Node best = first;
        queue.add(new Entry(first, bestDistance));
        for (int visited = 0; visited < limit && !queue.isEmpty(); ) {
            Node node = queue.poll().node();
            if (node.closed) continue;
            node.closed = true;
            visited++;
            double remaining = distance(node.cell, goal);
            if (remaining < bestDistance) {
                bestDistance = remaining;
                best = node;
            }
            if (remaining < 1) break;
            expandAll(terrain, nodes, queue, node, goal, maxDrop);
        }
        var path = new ArrayDeque<Cell>();
        for (Node node = best; node.parent != null; node = node.parent) path.addFirst(node.cell);
        return new ArrayList<>(path);
    }

    private static void expandAll(Terrain terrain, Map<Cell, Node> nodes, PriorityQueue<Entry> queue, Node node,
                                  Cell goal, int maxDrop) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx != 0 || dz != 0) expand(terrain, nodes, queue, node, dx, dz, goal, maxDrop);
            }
        }
    }

    private static void expand(Terrain terrain, Map<Cell, Node> nodes, PriorityQueue<Entry> queue, Node node,
                               int dx, int dz, Cell goal, int maxDrop) {
        int x = node.cell.x() + dx;
        int y = node.cell.y();
        int z = node.cell.z() + dz;
        boolean diagonal = dx != 0 && dz != 0;
        if (diagonal && !(clear(terrain, x, y, node.cell.z()) && clear(terrain, node.cell.x(), y, z))) return;
        int landing;
        double cost = diagonal ? DIAGONAL : 1;
        if (standable(terrain, x, y, z)) {
            landing = y;
        } else if (!diagonal && standable(terrain, x, y + 1, z) && terrain.open(node.cell.x(), y + 2, node.cell.z())) {
            landing = y + 1;
            cost += CLIMB_COST;
        } else if (clear(terrain, x, y, z)) {
            int drop = 1;
            while (drop <= maxDrop && terrain.open(x, y - drop, z) && !standable(terrain, x, y - drop, z)) drop++;
            if (drop > maxDrop || !standable(terrain, x, y - drop, z)) return;
            landing = y - drop;
            cost += drop * DROP_COST;
        } else {
            return;
        }
        if (terrain.swim(x, landing, z)) cost += SWIM_COST;
        Node next = nodes.computeIfAbsent(new Cell(x, landing, z), Node::new);
        double total = node.cost + cost;
        if (next.closed || total >= next.cost) return;
        next.cost = total;
        next.parent = node;
        queue.add(new Entry(next, goal == null ? total : total + distance(next.cell, goal)));
    }

    private static boolean clear(Terrain terrain, int x, int y, int z) {
        return terrain.open(x, y, z) && terrain.open(x, y + 1, z);
    }

    private static double distance(Cell a, Cell b) {
        int dx = Math.abs(a.x() - b.x());
        int dz = Math.abs(a.z() - b.z());
        return Math.max(dx, dz) + (DIAGONAL - 1) * Math.min(dx, dz) + Math.abs(a.y() - b.y()) * 0.5;
    }
}
