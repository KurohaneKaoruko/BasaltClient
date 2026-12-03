package mc.basalt.client.system.modules.ai;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Synchronous, bounded A* over integer feet positions. No Minecraft classes, world writes, or threads
 * are involved. A callback must describe a stable terrain snapshot for one invocation. If it reads
 * the live world, the caller must invoke this class on the client thread and check each edge again
 * before movement. A returned route is an immutable observation, not a guarantee about future terrain.
 */
public final class AIControlPathfinder {
    // Fixed neighbor order and queue tie breaking make identical requests deterministic.
    private static final int[][] DIRECTIONS = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
    private static final int[] HEIGHT_CHANGES = {0, 1, -1};
    private static final Comparator<Frontier> PRIORITY = Comparator
            .comparingLong((Frontier entry) -> entry.cost + entry.estimate)
            .thenComparingLong(Frontier::estimate)
            .thenComparingLong(Frontier::order);

    private AIControlPathfinder() { }

    /** BLOCKED includes unloaded cells, fluids, hazards, and unsuitable collision/support shapes. */
    public enum Cell { OPEN, SUPPORT, BLOCKED }

    public enum Status {
        REACHED("reached"), NO_PATH("no_path"), BUDGET_EXHAUSTED("budget_exhausted");

        private final String id;

        Status(String id) { this.id = id; }

        public String id() { return id; }
    }

    public record Node(int x, int y, int z) { }

    /** Inclusive cell bounds, including the floor, headroom, and clearance needed for a step. */
    public record Bounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        public Bounds {
            if (minX > maxX || minY > maxY || minZ > maxZ) {
                throw new IllegalArgumentException("Pathfinding bounds are inverted");
            }
        }

        public boolean contains(Node node) {
            return node != null && node.x >= minX && node.x <= maxX
                    && node.y >= minY && node.y <= maxY && node.z >= minZ && node.z <= maxZ;
        }
    }

    /**
     * OPEN is safe, empty body space; SUPPORT is a safe floor with sufficient top support, but is
     * not body space. Everything unsafe, unknown, unloaded, or outside the world is BLOCKED.
     * The callback must not load chunks. Null results fail closed as BLOCKED.
     */
    @FunctionalInterface
    public interface Traversability {
        Cell cell(int x, int y, int z);
    }

    /**
     * Successful nodes include both start and goal. Failures contain no partial route.
     * visitedNodes counts A* expansions, including the goal, and is zero for a reused route or an
     * already reached goal. Reuse validates safety but does not promise a newly shortest route.
     */
    public record Route(Status status, List<Node> nodes, int visitedNodes) {
        public Route {
            Objects.requireNonNull(status, "status");
            nodes = List.copyOf(nodes);
            if (visitedNodes < 0 || (status == Status.REACHED) != !nodes.isEmpty()) {
                throw new IllegalArgumentException("Invalid pathfinding route");
            }
        }

        public boolean reached() { return status == Status.REACHED; }
    }

    public static Route findPath(Node start, Node goal, Bounds bounds, int maxVisitedNodes,
                                 Traversability terrain) {
        return findPath(start, goal, bounds, maxVisitedNodes, terrain, null);
    }

    /**
     * Expands at most maxVisitedNodes nodes; work and storage are proportional to that limit.
     * The callback is never queried outside bounds, and each cell is read at most once per request.
     * An optional previous route avoids a full search for the same goal when start lies on its
     * remaining route and every remaining edge is still safe. Validation is also bounded by the
     * node limit. Invalid endpoints return NO_PATH without searching.
     */
    public static Route findPath(Node start, Node goal, Bounds bounds, int maxVisitedNodes,
                                 Traversability terrain, Route previous) {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(goal, "goal");
        if (maxVisitedNodes <= 0) throw new IllegalArgumentException("Pathfinding budget must be positive");
        Grid grid = new Grid(bounds, terrain);
        if (!bounds.contains(start) || !bounds.contains(goal)
                || !grid.canStand(start) || !grid.canStand(goal)) {
            return failure(Status.NO_PATH, 0);
        }
        if (start.equals(goal)) return new Route(Status.REACHED, List.of(start), 0);
        Route reused = reuse(start, goal, maxVisitedNodes, grid, previous);
        if (reused != null) return reused;

        PriorityQueue<Frontier> open = new PriorityQueue<>(PRIORITY);
        Map<Node, Integer> costs = new HashMap<>();
        Map<Node, Node> parents = new HashMap<>();
        Set<Node> closed = new HashSet<>();
        long order = 0;
        int visited = 0;
        costs.put(start, 0);
        open.add(new Frontier(start, 0, estimate(start, goal), order++));
        while (!open.isEmpty()) {
            Frontier current = open.remove();
            if (closed.contains(current.node) || current.cost != costs.get(current.node)) continue;
            if (visited == maxVisitedNodes) return failure(Status.BUDGET_EXHAUSTED, visited);
            closed.add(current.node);
            visited++;
            if (current.node.equals(goal)) return reached(goal, parents, visited);
            for (int[] direction : DIRECTIONS) {
                for (int height : HEIGHT_CHANGES) {
                    Node next = offset(current.node, direction[0], height, direction[1]);
                    if (next == null || closed.contains(next) || !grid.canTraverse(current.node, next)) continue;
                    int nextCost = current.cost + 1;
                    Integer oldCost = costs.get(next);
                    if (oldCost != null && oldCost <= nextCost) continue;
                    costs.put(next, nextCost);
                    parents.put(next, current.node);
                    open.add(new Frontier(next, nextCost, estimate(next, goal), order++));
                }
            }
        }
        return failure(Status.NO_PATH, visited);
    }

    /** Constant-size live validation for a service about to follow one previously planned edge. */
    public static boolean canTraverse(Node from, Node to, Bounds bounds, Traversability terrain) {
        return new Grid(bounds, terrain).canTraverse(from, to);
    }

    public static boolean canStand(Node node, Bounds bounds, Traversability terrain) {
        return new Grid(bounds, terrain).canStand(node);
    }

    private static Route reuse(Node start, Node goal, int limit, Grid grid, Route previous) {
        if (previous == null || !previous.reached()) return null;
        List<Node> nodes = previous.nodes;
        if (!nodes.get(nodes.size() - 1).equals(goal)) return null;
        int index = nodes.indexOf(start);
        if (index < 0 || nodes.size() - index > limit) return null;
        for (int next = index + 1; next < nodes.size(); next++) {
            if (!grid.canTraverse(nodes.get(next - 1), nodes.get(next))) return null;
        }
        return new Route(Status.REACHED, nodes.subList(index, nodes.size()), 0);
    }

    private static Route reached(Node goal, Map<Node, Node> parents, int visited) {
        List<Node> nodes = new ArrayList<>();
        for (Node node = goal; node != null; node = parents.get(node)) nodes.add(node);
        Collections.reverse(nodes);
        return new Route(Status.REACHED, nodes, visited);
    }

    private static Route failure(Status status, int visited) {
        return new Route(status, List.of(), visited);
    }

    private static long estimate(Node from, Node to) {
        long horizontal = Math.abs((long) from.x - to.x) + Math.abs((long) from.z - to.z);
        // A step changes one horizontal coordinate and can change height simultaneously.
        return Math.max(horizontal, Math.abs((long) from.y - to.y));
    }

    private static Node offset(Node node, int dx, int dy, int dz) {
        long x = (long) node.x + dx;
        long y = (long) node.y + dy;
        long z = (long) node.z + dz;
        if (x < Integer.MIN_VALUE || x > Integer.MAX_VALUE || y < Integer.MIN_VALUE
                || y > Integer.MAX_VALUE || z < Integer.MIN_VALUE || z > Integer.MAX_VALUE) return null;
        return new Node((int) x, (int) y, (int) z);
    }

    private record Frontier(Node node, int cost, long estimate, long order) { }

    private static final class Grid {
        private final Bounds bounds;
        private final Traversability terrain;
        private final Map<Node, Cell> cells = new HashMap<>();

        private Grid(Bounds bounds, Traversability terrain) {
            this.bounds = Objects.requireNonNull(bounds, "bounds");
            this.terrain = Objects.requireNonNull(terrain, "terrain");
        }

        private Cell cell(Node node) {
            if (!bounds.contains(node)) return Cell.BLOCKED;
            return cells.computeIfAbsent(node, position -> {
                Cell cell = terrain.cell(position.x, position.y, position.z);
                return cell == null ? Cell.BLOCKED : cell;
            });
        }

        private boolean canStand(Node node) {
            return bounds.contains(node) && cell(node) == Cell.OPEN
                    && cell(offset(node, 0, 1, 0)) == Cell.OPEN
                    && cell(offset(node, 0, -1, 0)) == Cell.SUPPORT;
        }

        private boolean canTraverse(Node from, Node to) {
            if (!bounds.contains(from) || !bounds.contains(to)) return false;
            long horizontal = Math.abs((long) from.x - to.x) + Math.abs((long) from.z - to.z);
            long height = (long) to.y - from.y;
            if (horizontal != 1 || height < -1 || height > 1 || !canStand(from) || !canStand(to)) return false;
            if (height > 0) return cell(offset(from, 0, 2, 0)) == Cell.OPEN;
            if (height < 0) return cell(offset(to, 0, 2, 0)) == Cell.OPEN;
            return true;
        }
    }
}
