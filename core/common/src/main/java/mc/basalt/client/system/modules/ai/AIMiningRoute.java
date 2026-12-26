package mc.basalt.client.system.modules.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/** Bounded weighted A*: walking is cheap; clearing body/headroom is explicit and expensive. */
public final class AIMiningRoute {
    public enum Cell { OPEN, DIG, SOLID, BLOCKED }
    @FunctionalInterface public interface Terrain { Cell cell(int x, int y, int z); }
    public record Path(List<AIControlPathfinder.Node> nodes, int visited) {
        public Path { nodes = List.copyOf(nodes); }
        public boolean reached() { return !nodes.isEmpty(); }
    }
    private record Entry(AIControlPathfinder.Node node, int cost, long estimate, long order) { }
    private static final int[][] DIRECTIONS = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
    private AIMiningRoute() { }

    public static Path find(AIControlPathfinder.Node start, AIControlPathfinder.Node goal,
                            AIControlPathfinder.Bounds bounds, int budget, boolean dig, Terrain terrain) {
        if (budget < 1 || budget > 8192) throw new IllegalArgumentException("Invalid excavation search budget");
        Grid grid = new Grid(bounds, terrain, dig);
        if (!grid.stand(start) || !grid.stand(goal)) return new Path(List.of(), 0);
        PriorityQueue<Entry> queue = new PriorityQueue<>(Comparator.comparingLong((Entry e) -> e.cost + e.estimate)
                .thenComparingLong(Entry::estimate).thenComparingLong(Entry::order));
        Map<AIControlPathfinder.Node, Integer> costs = new HashMap<>();
        Map<AIControlPathfinder.Node, AIControlPathfinder.Node> parents = new HashMap<>();
        Set<AIControlPathfinder.Node> closed = new HashSet<>();
        long order = 0; int visited = 0;
        costs.put(start, 0); queue.add(new Entry(start, 0, estimate(start, goal), order++));
        while (!queue.isEmpty() && visited < budget) {
            Entry entry = queue.remove();
            if (!closed.add(entry.node)) continue;
            visited++;
            if (entry.node.equals(goal)) {
                ArrayList<AIControlPathfinder.Node> path = new ArrayList<>();
                for (var node = goal; node != null; node = parents.get(node)) path.add(node);
                java.util.Collections.reverse(path);
                return new Path(path, visited);
            }
            for (int[] direction : DIRECTIONS) for (int dy : new int[] {0, -1, 1}) {
                var next = new AIControlPathfinder.Node(entry.node.x() + direction[0], entry.node.y() + dy, entry.node.z() + direction[1]);
                if (closed.contains(next) || !grid.edge(entry.node, next)) continue;
                int cost = entry.cost + 10 + (dy == 0 ? 0 : 4) + grid.digCost(next);
                if (dy > 0 && grid.at(entry.node.x(), entry.node.y() + 2, entry.node.z()) == Cell.DIG) cost += 80;
                if (cost >= costs.getOrDefault(next, Integer.MAX_VALUE)) continue;
                costs.put(next, cost); parents.put(next, entry.node);
                queue.add(new Entry(next, cost, estimate(next, goal), order++));
            }
        }
        return new Path(List.of(), visited);
    }

    private static long estimate(AIControlPathfinder.Node a, AIControlPathfinder.Node b) {
        return 10 * Math.max(Math.abs((long) a.x() - b.x()) + Math.abs((long) a.z() - b.z()), Math.abs((long) a.y() - b.y()));
    }

    private static final class Grid {
        final AIControlPathfinder.Bounds bounds;
        final Terrain terrain;
        final boolean dig;
        final Map<AIControlPathfinder.Node, Cell> cells = new HashMap<>();
        Grid(AIControlPathfinder.Bounds bounds, Terrain terrain, boolean dig) { this.bounds = bounds; this.terrain = terrain; this.dig = dig; }
        Cell at(int x, int y, int z) {
            var node = new AIControlPathfinder.Node(x, y, z);
            if (!bounds.contains(node)) return Cell.BLOCKED;
            return cells.computeIfAbsent(node, ignored -> { Cell value = terrain.cell(x, y, z); return value == null ? Cell.BLOCKED : value; });
        }
        boolean body(Cell cell) { return cell == Cell.OPEN || dig && cell == Cell.DIG; }
        boolean stand(AIControlPathfinder.Node n) {
            Cell floor = at(n.x(), n.y() - 1, n.z());
            return body(at(n.x(), n.y(), n.z())) && body(at(n.x(), n.y() + 1, n.z())) && (floor == Cell.DIG || floor == Cell.SOLID);
        }
        boolean edge(AIControlPathfinder.Node from, AIControlPathfinder.Node to) {
            if (!stand(to)) return false;
            if (to.y() > from.y()) return body(at(from.x(), from.y() + 2, from.z()));
            if (to.y() < from.y()) return body(at(to.x(), to.y() + 2, to.z()));
            return true;
        }
        int digCost(AIControlPathfinder.Node n) {
            return (at(n.x(), n.y(), n.z()) == Cell.DIG ? 80 : 0) + (at(n.x(), n.y() + 1, n.z()) == Cell.DIG ? 80 : 0);
        }
    }
}
