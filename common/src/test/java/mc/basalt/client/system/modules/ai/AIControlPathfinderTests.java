package mc.basalt.client.system.modules.ai;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import mc.basalt.client.system.modules.ai.AIControlPathfinder.Bounds;
import mc.basalt.client.system.modules.ai.AIControlPathfinder.Cell;
import mc.basalt.client.system.modules.ai.AIControlPathfinder.Node;
import mc.basalt.client.system.modules.ai.AIControlPathfinder.Route;
import mc.basalt.client.system.modules.ai.AIControlPathfinder.Status;
import mc.basalt.client.system.modules.ai.AIControlPathfinder.Traversability;

/** Standalone Java 17 checks; no game initialization, loader, network, or test dependency is needed. */
public final class AIControlPathfinderTests {
    private static int checks;

    private AIControlPathfinderTests() { }

    public static void main(String[] args) {
        mazeDetour();
        cardinalMovement();
        stepsAndClearance();
        unsafeTerrain();
        limitsAndNegativeCoordinates();
        integerEdges();
        unreachableTarget();
        immutableAndStaleRoutes();
        synchronousSnapshotReads();
        System.out.println("AIControl pathfinder checks passed: " + checks);
    }

    private static void mazeDetour() {
        Bounds bounds = new Bounds(0, 0, 0, 6, 4, 4);
        Map<Node, Cell> walls = new HashMap<>();
        for (int z = 0; z < 4; z++) wall(walls, 2, z);
        for (int z = 1; z <= 4; z++) wall(walls, 4, z);
        Traversability terrain = flat(0, walls);
        Node start = new Node(0, 1, 1);
        Node goal = new Node(6, 1, 1);
        Route route = AIControlPathfinder.findPath(start, goal, bounds, 128, terrain);
        check(route.reached() && route.nodes().size() == 15,
                "A* finds the shortest 14-move path through two alternating maze openings");
        check(route.nodes().contains(new Node(2, 1, 4)) && route.nodes().contains(new Node(4, 1, 0)),
                "The detour passes through both actual openings instead of through obstacles");
        check(route.nodes().stream().allMatch(node -> node.y() == 1),
                "A two-block wall cannot be implicitly climbed or broken");
        validRoute(route, start, goal, bounds, terrain);
        Route repeated = AIControlPathfinder.findPath(start, goal, bounds, 128, terrain);
        check(route.equals(repeated), "The same snapshot, endpoints, and limits produce the same route and visit count");
    }

    private static void cardinalMovement() {
        Bounds bounds = new Bounds(0, 0, 0, 1, 4, 1);
        Map<Node, Cell> walls = new HashMap<>();
        wall(walls, 1, 0);
        wall(walls, 0, 1);
        Traversability terrain = flat(0, walls);
        Node start = new Node(0, 1, 0);
        Node goal = new Node(1, 1, 1);
        Route route = AIControlPathfinder.findPath(start, goal, bounds, 16, terrain);
        check(route.status() == Status.NO_PATH && route.nodes().isEmpty(),
                "Diagonal corner cutting cannot escape two adjacent walls");
        check(!AIControlPathfinder.canTraverse(start, goal, bounds, terrain),
                "Live edge validation rejects diagonal movement too");
        check(!AIControlPathfinder.canTraverse(start, new Node(0, 2, 0), bounds, terrain),
                "Pure vertical motion is not a walk or a step");

        Bounds gapBounds = new Bounds(0, -2, 0, 2, 3, 0);
        Traversability gap = (x, y, z) -> x == 1 ? Cell.OPEN : y <= 0 ? Cell.SUPPORT : Cell.OPEN;
        Route acrossGap = AIControlPathfinder.findPath(start, new Node(2, 1, 0), gapBounds, 16, gap);
        check(acrossGap.status() == Status.NO_PATH, "A missing floor cannot be crossed by an implicit gap jump or placing");
    }

    private static void stepsAndClearance() {
        Bounds bounds = new Bounds(0, -2, 0, 4, 5, 0);
        int[] heights = {0, 1, 1, 0, 0};
        Traversability stairs = (x, y, z) -> y <= heights[x] ? Cell.SUPPORT : Cell.OPEN;
        Node start = new Node(0, 1, 0);
        Node goal = new Node(4, 1, 0);
        Route route = AIControlPathfinder.findPath(start, goal, bounds, 32, stairs);
        check(route.nodes().equals(List.of(start, new Node(1, 2, 0), new Node(2, 2, 0),
                        new Node(3, 1, 0), goal)),
                "A corridor route explicitly records one-block ascent and descent");
        validRoute(route, start, goal, bounds, stairs);
        Route reverse = AIControlPathfinder.findPath(goal, start, bounds, 32, stairs);
        validRoute(reverse, goal, start, bounds, stairs);

        Bounds pair = new Bounds(0, -2, 0, 1, 5, 0);
        Traversability cliff = (x, y, z) -> y <= (x == 0 ? 0 : 2) ? Cell.SUPPORT : Cell.OPEN;
        Node upper = new Node(1, 3, 0);
        check(AIControlPathfinder.findPath(start, upper, pair, 16, cliff).status() == Status.NO_PATH,
                "A two-block ascent is unreachable without breaking or placing");
        check(AIControlPathfinder.findPath(upper, start, pair, 16, cliff).status() == Status.NO_PATH,
                "A two-block drop is rejected even when its landing has support");

        Traversability lowCeiling = (x, y, z) -> x == 0 && y == 3 ? Cell.SUPPORT
                : y <= (x == 0 ? 0 : 1) ? Cell.SUPPORT : Cell.OPEN;
        Node step = new Node(1, 2, 0);
        check(AIControlPathfinder.canStand(start, pair, lowCeiling)
                        && AIControlPathfinder.canStand(step, pair, lowCeiling),
                "Both endpoints can be standable despite blocked jump clearance");
        check(AIControlPathfinder.findPath(start, step, pair, 16, lowCeiling).status() == Status.NO_PATH,
                "Stepping up also needs clearance above the source head");
        check(AIControlPathfinder.findPath(step, start, pair, 16, lowCeiling).status() == Status.NO_PATH,
                "A one-block descent needs clearance at the source head height over the landing");
    }

    private static void unsafeTerrain() {
        Bounds bounds = new Bounds(0, 0, 0, 4, 4, 2);
        Map<Node, Cell> unsafe = new HashMap<>();
        unsafe.put(new Node(2, 0, 0), Cell.OPEN); // Void: no supporting floor.
        unsafe.put(new Node(2, 1, 1), Cell.BLOCKED); // Fluid or another unsafe body cell.
        unsafe.put(new Node(2, 2, 1), Cell.BLOCKED);
        Traversability terrain = flat(0, unsafe);
        Node start = new Node(0, 1, 1);
        Node goal = new Node(4, 1, 1);
        Route route = AIControlPathfinder.findPath(start, goal, bounds, 64, terrain);
        check(route.reached() && route.nodes().contains(new Node(2, 1, 2)),
                "Fluid and void columns force a detour onto supported dry ground");
        check(route.nodes().stream().noneMatch(node -> node.x() == 2 && node.z() != 2),
                "No returned waypoint uses the hazardous or unsupported columns");
        validRoute(route, start, goal, bounds, terrain);

        Traversability unloaded = (x, y, z) -> x == 2 && z == 2 ? Cell.BLOCKED : terrain.cell(x, y, z);
        Route blocked = AIControlPathfinder.findPath(start, goal, bounds, 64, unloaded);
        check(blocked.status() == Status.NO_PATH && blocked.nodes().isEmpty(),
                "An unloaded last crossing cannot be treated as traversable or as a floor");
        Route unsafeGoal = AIControlPathfinder.findPath(start, new Node(2, 1, 1), bounds, 64, terrain);
        check(unsafeGoal.status() == Status.NO_PATH && unsafeGoal.visitedNodes() == 0,
                "An unsafe target fails before searching");
        check(!AIControlPathfinder.canStand(new Node(2, 1, 0), bounds, terrain),
                "A body-clear cell over a void is not standable");
        check(AIControlPathfinder.findPath(start, goal, bounds, 64, (x, y, z) -> null).status() == Status.NO_PATH,
                "Unknown callback results fail closed");
    }

    private static void limitsAndNegativeCoordinates() {
        Bounds bounds = new Bounds(-4, -2, -4, 4, 3, 4);
        Traversability terrain = flat(-1, Map.of());
        Node start = new Node(-3, 0, -2);
        Node goal = new Node(3, 0, -2);
        Route budget = AIControlPathfinder.findPath(start, goal, bounds, 2, terrain);
        check(budget.status() == Status.BUDGET_EXHAUSTED && budget.visitedNodes() == 2 && budget.nodes().isEmpty(),
                "The expansion budget is exact and never returns a partial route as success");
        Route route = AIControlPathfinder.findPath(start, goal, bounds, 7, terrain);
        check(route.reached() && route.nodes().size() == 7 && route.visitedNodes() == 7,
                "A route reaching its goal on the last allowed expansion succeeds across negative coordinates");
        validRoute(route, start, goal, bounds, terrain);

        AtomicInteger calls = new AtomicInteger();
        Traversability counted = (x, y, z) -> {
            calls.incrementAndGet();
            check(bounds.contains(new Node(x, y, z)), "Callback queries stay inside inclusive coordinate bounds");
            return terrain.cell(x, y, z);
        };
        Route outside = AIControlPathfinder.findPath(start, new Node(5, 0, -2), bounds, 32, counted);
        check(outside.status() == Status.NO_PATH && outside.visitedNodes() == 0 && calls.get() == 0,
                "An out-of-bounds goal performs neither world queries nor search");
        Route outsideStart = AIControlPathfinder.findPath(new Node(-5, 0, 0), goal, bounds, 32, counted);
        check(outsideStart.status() == Status.NO_PATH && calls.get() == 0,
                "An out-of-bounds start also performs no world queries");
        expectInvalid(() -> AIControlPathfinder.findPath(start, goal, bounds, 0, terrain));
        expectInvalid(() -> AIControlPathfinder.findPath(start, goal, bounds, -1, terrain));
        expectInvalid(() -> new Bounds(1, 0, 0, -1, 3, 0));

        Bounds small = new Bounds(-1, 0, -1, 1, 3, 1);
        Traversability wall = (x, y, z) -> {
            check(small.contains(new Node(x, y, z)), "Search never queries a possible detour beyond its bounds");
            return y == 0 ? Cell.SUPPORT : x == 0 && y <= 2 ? Cell.BLOCKED : Cell.OPEN;
        };
        check(AIControlPathfinder.findPath(new Node(-1, 1, 0), new Node(1, 1, 0), small, 32, wall)
                        .status() == Status.NO_PATH,
                "A wall spanning the allowed area cannot be bypassed outside coordinate limits");
    }

    private static void integerEdges() {
        Traversability terrain = flat(0, Map.of());
        Bounds positive = new Bounds(Integer.MAX_VALUE - 2, 0, 0, Integer.MAX_VALUE, 3, 0);
        Node start = new Node(Integer.MAX_VALUE - 1, 1, 0);
        Node goal = new Node(Integer.MAX_VALUE, 1, 0);
        Route route = AIControlPathfinder.findPath(start, goal, positive, 4, terrain);
        check(route.reached() && route.nodes().equals(List.of(start, goal)),
                "Neighbor generation near the maximum integer does not overflow");
        Bounds negative = new Bounds(Integer.MIN_VALUE, 0, 0, Integer.MIN_VALUE + 2, 3, 0);
        check(AIControlPathfinder.findPath(new Node(Integer.MIN_VALUE + 1, 1, 0),
                        new Node(Integer.MIN_VALUE, 1, 0), negative, 4, terrain).reached(),
                "Neighbor generation near the minimum integer does not overflow");
        Bounds wide = new Bounds(Integer.MIN_VALUE, 0, 0, Integer.MAX_VALUE, 3, 0);
        Route distant = AIControlPathfinder.findPath(new Node(Integer.MIN_VALUE, 1, 0),
                new Node(Integer.MAX_VALUE, 1, 0), wide, 3, terrain);
        check(distant.status() == Status.BUDGET_EXHAUSTED && distant.visitedNodes() == 3,
                "A coordinate difference larger than an integer cannot wrap into a short path or heuristic");
        Bounds height = new Bounds(0, Integer.MIN_VALUE, 0, 0, Integer.MAX_VALUE, 0);
        Traversability noWrappedFloor = (x, y, z) -> {
            check(y != Integer.MAX_VALUE, "Floor offset below the minimum integer never wraps upward");
            return Cell.OPEN;
        };
        check(!AIControlPathfinder.canStand(new Node(0, Integer.MIN_VALUE, 0), height, noWrappedFloor),
                "A floor below integer range is unavailable");
        check(!AIControlPathfinder.canStand(new Node(0, Integer.MAX_VALUE, 0), height, terrain),
                "Headroom above integer range is unavailable");
    }

    private static void unreachableTarget() {
        Bounds bounds = new Bounds(0, 0, 0, 4, 4, 4);
        Map<Node, Cell> walls = new HashMap<>();
        for (int z = 0; z <= 4; z++) wall(walls, 2, z);
        Traversability terrain = flat(0, walls);
        Node start = new Node(0, 1, 2);
        Node goal = new Node(4, 1, 2);
        Route route = AIControlPathfinder.findPath(start, goal, bounds, 64, terrain);
        check(route.status() == Status.NO_PATH && route.visitedNodes() == 10 && route.nodes().isEmpty(),
                "An unreachable standable target exhausts only its finite reachable component");
        Route same = AIControlPathfinder.findPath(start, start, bounds, 1, terrain);
        check(same.reached() && same.nodes().equals(List.of(start)) && same.visitedNodes() == 0,
                "An already reached goal avoids A* entirely");
        Node wall = new Node(2, 1, 2);
        check(AIControlPathfinder.findPath(wall, wall, bounds, 1, terrain).status() == Status.NO_PATH,
                "Identical endpoints do not bypass endpoint safety");
        check("reached".equals(Status.REACHED.id()) && "no_path".equals(Status.NO_PATH.id())
                        && "budget_exhausted".equals(Status.BUDGET_EXHAUSTED.id()),
                "Route statuses expose stable integration identifiers");
    }

    private static void immutableAndStaleRoutes() {
        Bounds bounds = new Bounds(0, 0, 0, 4, 4, 2);
        Traversability original = flat(0, Map.of());
        Node start = new Node(0, 1, 1);
        Node goal = new Node(4, 1, 1);
        Route first = AIControlPathfinder.findPath(start, goal, bounds, 64, original);
        List<Node> before = List.copyOf(first.nodes());
        try {
            first.nodes().clear();
            throw new AssertionError("Route nodes were mutable");
        } catch (UnsupportedOperationException expected) { checks++; }
        List<Node> supplied = new ArrayList<>(first.nodes());
        Route copied = new Route(Status.REACHED, supplied, first.visitedNodes());
        supplied.clear();
        check(copied.nodes().equals(before), "Route construction defensively copies a caller-supplied list");

        Route reused = AIControlPathfinder.findPath(start, goal, bounds, 64, original, first);
        check(reused.visitedNodes() == 0 && reused.nodes().equals(before),
                "The same goal reuses a currently valid route without searching");
        Node progressed = first.nodes().get(1);
        Route suffix = AIControlPathfinder.findPath(progressed, goal, bounds, 64, original, first);
        check(suffix.visitedNodes() == 0 && suffix.nodes().equals(before.subList(1, before.size())),
                "Progress along the same route reuses only the remaining immutable suffix");
        Route tooSmall = AIControlPathfinder.findPath(start, goal, bounds, 2, original, first);
        check(tooSmall.status() == Status.BUDGET_EXHAUSTED && tooSmall.visitedNodes() == 2,
                "A previous route cannot bypass a tighter validation and expansion limit");

        Map<Node, Cell> changedCells = new HashMap<>();
        wall(changedCells, progressed.x(), progressed.z());
        Traversability changed = flat(0, changedCells);
        check(!AIControlPathfinder.canTraverse(start, progressed, bounds, changed),
                "Live edge validation rejects a stale next waypoint");
        Route detour = AIControlPathfinder.findPath(start, goal, bounds, 64, changed, first);
        check(detour.reached() && detour.visitedNodes() > 0 && !detour.nodes().contains(progressed),
                "A new obstacle invalidates cached safety and triggers a fresh detour search");
        validRoute(detour, start, goal, bounds, changed);
        check(first.nodes().equals(before) && suffix.nodes().equals(before.subList(1, before.size())),
                "Replanning against changed terrain cannot mutate earlier path observations");

        Map<Node, Cell> laterCells = new HashMap<>();
        wall(laterCells, 3, 1);
        Route laterObstacle = AIControlPathfinder.findPath(start, goal, bounds, 64, flat(0, laterCells), first);
        check(laterObstacle.reached() && laterObstacle.visitedNodes() > 0
                        && !laterObstacle.nodes().contains(new Node(3, 1, 1)),
                "Reuse checks the whole remaining route, including obstacles beyond its next step");
        Node otherGoal = new Node(4, 1, 2);
        Route other = AIControlPathfinder.findPath(start, otherGoal, bounds, 64, original, first);
        check(other.reached() && other.visitedNodes() > 0
                        && other.nodes().get(other.nodes().size() - 1).equals(otherGoal),
                "A previous route for another goal is never silently reused");
        Route offRoute = AIControlPathfinder.findPath(new Node(0, 1, 0), goal, bounds, 64, original, first);
        check(offRoute.reached() && offRoute.visitedNodes() > 0,
                "A start displaced off the old route triggers a new search");
    }

    private static void synchronousSnapshotReads() {
        Bounds bounds = new Bounds(-2, 0, -2, 2, 4, 2);
        Thread owner = Thread.currentThread();
        Map<Node, Integer> reads = new HashMap<>();
        Traversability terrain = (x, y, z) -> {
            check(Thread.currentThread() == owner, "Terrain callbacks stay on the invoking thread");
            Node node = new Node(x, y, z);
            check(bounds.contains(node), "Support and headroom queries also obey bounds");
            reads.merge(node, 1, Integer::sum);
            return y == 0 ? Cell.SUPPORT : Cell.OPEN;
        };
        Route route = AIControlPathfinder.findPath(new Node(-2, 1, -2), new Node(2, 1, 2), bounds, 64, terrain);
        check(route.reached() && reads.values().stream().allMatch(count -> count == 1),
                "Each terrain cell is captured only once in a search's local snapshot");
    }

    private static Traversability flat(int floorY, Map<Node, Cell> overrides) {
        Map<Node, Cell> snapshot = Map.copyOf(overrides);
        return (x, y, z) -> snapshot.getOrDefault(new Node(x, y, z), y <= floorY ? Cell.SUPPORT : Cell.OPEN);
    }

    private static void wall(Map<Node, Cell> cells, int x, int z) {
        cells.put(new Node(x, 1, z), Cell.BLOCKED);
        cells.put(new Node(x, 2, z), Cell.BLOCKED);
    }

    private static void validRoute(Route route, Node start, Node goal, Bounds bounds, Traversability terrain) {
        check(route.reached() && route.nodes().get(0).equals(start)
                        && route.nodes().get(route.nodes().size() - 1).equals(goal),
                "A successful route includes its exact start and target");
        for (Node node : route.nodes()) {
            check(bounds.contains(node) && AIControlPathfinder.canStand(node, bounds, terrain),
                    "Each waypoint is bounded, body-clear, and supported");
        }
        for (int index = 1; index < route.nodes().size(); index++) {
            Node from = route.nodes().get(index - 1);
            Node to = route.nodes().get(index);
            check(Math.abs((long) from.x() - to.x()) + Math.abs((long) from.z() - to.z()) == 1
                            && Math.abs((long) from.y() - to.y()) <= 1,
                    "Each route edge is a cardinal move with at most one block of height change");
            check(AIControlPathfinder.canTraverse(from, to, bounds, terrain),
                    "Each returned edge also passes live clearance validation");
        }
    }

    private static void expectInvalid(Runnable action) {
        try {
            action.run();
            throw new AssertionError("Invalid pathfinding limits were accepted");
        } catch (IllegalArgumentException expected) { checks++; }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
