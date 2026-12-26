package mc.basalt.addons.tfc.knapping;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Pure checks, with an independent coordinate-array placement reference. */
public final class KnappingTests {
    private static int checks;
    private KnappingTests() { }

    public static void run() {
        checks = 0;
        patterns(); reference(); controller(); batch(); material(); layout();
        System.out.println("TFC knapping checks passed: " + checks);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static void patterns() {
        KnappingPattern asymmetric = new KnappingPattern(3, 2, 0b001_111, false);
        int mirror = independent(asymmetric, 2, 3, true);
        var exact = KnappingPlanner.preview(mirror, asymmetric);
        check(exact.reachable() && exact.target() == mirror && exact.remaining() == 0, "Horizontal mirror and translation match");
        check(exact.mirrored() && exact.left() == 2 && exact.top() == 3, "Asymmetric placement is preserved");
        int rotated = (1 << 0) | (1 << 1) | (1 << 6) | (1 << 11);
        check(!KnappingPlanner.preview(rotated, asymmetric).reachable(), "No invented rotation or vertical reflection");
        var outside = new KnappingPattern(1, 1, 0, true);
        int oneMissing = KnappingPattern.FULL & ~(1 << 19);
        var small = KnappingPlanner.preview(oneMissing, outside);
        check(small.reachable() && small.target() == oneMissing && small.remaining() == 0, "Outside-on can preserve 24 cells");
        check(!KnappingPlanner.preview(oneMissing & ~(1 << 7), outside).reachable(), "Irreversible outside material removal is rejected");
        var one = KnappingPlanner.preview(KnappingPattern.FULL, new KnappingPattern(1, 1, 1, false));
        check(one.target() == 1 && !one.mirrored() && one.left() == 0 && one.top() == 0, "Ties are deterministic");
        check(KnappingPlanner.preview(0, new KnappingPattern(5, 5, 0, false)).remaining() == 0, "Empty exact grid needs zero steps");
        check(!KnappingPlanner.preview(0, new KnappingPattern(5, 5, 1, false)).reachable(), "Removed keep cell cannot be restored");
        for (int dimension : new int[]{0, 6}) {
            boolean failed = false;
            try { new KnappingPattern(dimension, 1, 0, false); } catch (IllegalArgumentException expected) { failed = true; }
            check(failed, "Invalid dimensions are rejected");
        }
    }

    private static int independent(KnappingPattern pattern, int left, int top, boolean mirror) {
        boolean[][] grid = new boolean[5][5];
        for (int y = 0; y < 5; y++) {
            for (int x = 0; x < 5; x++) grid[y][x] = pattern.outsideOn();
        }
        for (int y = 0; y < pattern.height(); y++) {
            for (int x = 0; x < pattern.width(); x++) {
                int destination = mirror ? pattern.width() - 1 - x : x;
                grid[top + y][left + destination] = (pattern.bits() / (1 << (x + pattern.width() * y))) % 2 != 0;
            }
        }
        int value = 0;
        for (int y = 4; y >= 0; y--) {
            for (int x = 4; x >= 0; x--) value = 2 * value + (grid[y][x] ? 1 : 0);
        }
        return value;
    }

    private static List<Integer> placements(KnappingPattern pattern) {
        List<Integer> placements = new ArrayList<>();
        for (int x = 0; x + pattern.width() <= 5; x++) {
            for (int y = 0; y + pattern.height() <= 5; y++) {
                placements.add(independent(pattern, x, y, false));
                placements.add(independent(pattern, x, y, true));
            }
        }
        return placements;
    }

    private static void reference() {
        Random random = new Random(0xBA5A17);
        for (int width = 1; width <= 5; width++) {
            for (int height = 1; height <= 5; height++) {
                for (int sample = 0; sample < 90; sample++) {
                    KnappingPattern pattern = new KnappingPattern(width, height,
                            random.nextInt() & ((1 << (width * height)) - 1), sample % 2 == 0);
                    List<Integer> options = placements(pattern);
                    int valid = options.get(random.nextInt(options.size()));
                    int current = sample % 3 == 0 ? random.nextInt() & KnappingPattern.FULL
                            : valid | random.nextInt() & KnappingPattern.FULL;
                    var actual = KnappingPlanner.preview(current, pattern);
                    int missing = Integer.MAX_VALUE, remaining = Integer.MAX_VALUE, expected = -1;
                    for (int option : options) {
                        int m = Integer.bitCount(option & ~current), r = Integer.bitCount(current & ~option);
                        if (m < missing || m == missing && r < remaining) {
                            missing = m; remaining = r; expected = option;
                        }
                    }
                    check(options.contains(actual.target()), "Chosen target is accepted by the independent matcher");
                    check(actual.target() == expected, "Best reachable placement and tie order match the reference");
                    check(Integer.bitCount(actual.missing()) == missing && actual.remaining() == remaining, "Removal/missing costs match");
                    check(actual.reachable() == (missing == 0), "Reachability never repairs removed cells");
                }
            }
        }
    }

    private static void controller() {
        var controller = new KnappingController();
        Object menu = new Object(), recipe = new Object();
        int full = KnappingPattern.FULL, goal = full & ~3;
        check(controller.next(menu, recipe, full, true, true, false, 0, 2) == -1, "Idle module does not chip");
        check(controller.start(menu, recipe, full, goal, 0), "Explicit start accepted");
        check(controller.next(menu, recipe, full, true, true, false, 0, 2) == 0, "First unwanted cell sent once");
        check(controller.next(menu, recipe, full & ~1, true, true, false, 1, 2) == -1, "Click delay respected");
        check(controller.next(menu, recipe, full & ~1, true, true, false, 2, 2) == 1, "Second unwanted cell sent once");
        check(controller.state() == KnappingController.State.WAITING, "Final predicted cell waits for authoritative result");
        check(controller.next(menu, recipe, goal, true, true, false, 3, 2) == -1 && controller.running(), "No result is not called success");
        check(controller.next(menu, recipe, goal, true, true, true, 4, 2) == -1
                && controller.state() == KnappingController.State.COMPLETE, "Matching server result completes the run");
        check(controller.next(menu, recipe, full, true, true, false, 300, 2) == -1, "Collecting output cannot start another craft");
        for (int cause = 0; cause < 5; cause++) {
            controller.start(menu, recipe, full, goal, 0);
            int cell = controller.next(cause == 0 ? new Object() : menu, cause == 1 ? new Object() : recipe,
                    cause == 2 ? full & ~8 : full, cause != 3, cause != 4, false, 0, 1);
            check(cell == -1 && controller.state() == KnappingController.State.STOPPED, "Context, recipe, pattern or material change stops");
            check(controller.next(menu, recipe, full, true, true, false, 20, 1) == -1, "Stopped run never resumes itself");
        }
        controller.start(menu, recipe, full, full, 10);
        check(controller.state() == KnappingController.State.WAITING, "Zero-step plan still confirms output");
        controller.next(menu, recipe, full, true, true, false, 109, 1);
        check(controller.running(), "Wait remains bounded but not premature");
        controller.next(menu, recipe, full, true, true, false, 110, 1);
        check(controller.reason() == KnappingController.Stop.TIMEOUT && !controller.running(), "Missing output times out");
        check(controller.next(menu, recipe, full, true, true, true, 111, 1) == -1
                && controller.state() == KnappingController.State.STOPPED, "Late output does not restart or change timeout result");
        controller.start(menu, recipe, full, goal, 0);
        controller.stop(KnappingController.Stop.MANUAL);
        check(controller.next(menu, recipe, full, true, true, false, 5, 1) == -1, "Manual interaction takes priority");
        controller.reset();
        check(controller.state() == KnappingController.State.IDLE && controller.sent() == 0, "Disable resets queued work");
        check(!controller.start(menu, recipe, 0, 1, 0), "Invalid start cannot recreate a keep cell");
    }

    private static void material() {
        check(KnappingMaterial.valid(2, 2, 1, false, false, true), "Unmodified rock source valid");
        check(KnappingMaterial.valid(2, 2, 1, false, true, true), "Pending source-count synchronization allowed");
        check(KnappingMaterial.valid(2, 1, 1, false, true, true), "Normal first-click decrement allowed");
        check(!KnappingMaterial.valid(2, 1, 1, false, false, true), "Unexplained count change rejected");
        check(!KnappingMaterial.valid(2, 3, 1, false, true, true), "Added/replaced source rejected");
        check(!KnappingMaterial.valid(2, 1, 1, false, true, false), "Different data cannot masquerade as normal consumption");
        check(KnappingMaterial.valid(1, 0, 1, false, true, false), "Exact exhaustion can finish a first-click recipe");
        check(!KnappingMaterial.valid(2, 0, 1, false, true, false), "Unexpected empty source rejected");
        check(KnappingMaterial.valid(5, 5, 5, true, true, true), "Clay is retained until collection");
        check(!KnappingMaterial.valid(5, 0, 5, true, true, false), "Premature completion-consumption rejected");
    }

    private static void batch() {
        for (int requested = 2; requested <= 64; requested++) {
            var batch = new KnappingBatch(requested, 0);
            for (int completed = 0; completed < requested; completed++) {
                check(batch.running() && batch.state() == KnappingBatch.State.CRAFTING && batch.completed() == completed,
                        "Batch starts each individually authorized craft only once");
                batch.collected(1);
                check(batch.completed() == completed, "Predicted output without collection cannot count a craft");
                batch.collecting(10);
                check(!batch.timedOut(109) && batch.timedOut(110), "Collection confirmation has a bounded 100-tick timeout");
                batch.collected(20);
                check(batch.completed() == completed + 1, "Only confirmed inventory collection increments the batch");
                batch.collected(21);
                check(batch.completed() == completed + 1, "Duplicate confirmation cannot double-count a craft");
                if (completed + 1 < requested) {
                    check(batch.state() == KnappingBatch.State.REOPENING, "Another craft must use a newly opened native menu");
                    batch.reopened(30);
                }
            }
            check(!batch.running() && batch.state() == KnappingBatch.State.COMPLETE && batch.requested() == requested,
                    "Finite batch stops exactly at the requested craft count");
            batch.reopened(500);
            check(!batch.running(), "Late menu cannot restart a completed batch");
        }
        for (var phase : new KnappingBatch.State[] {KnappingBatch.State.CRAFTING, KnappingBatch.State.COLLECTING, KnappingBatch.State.REOPENING}) {
            var batch = new KnappingBatch(4, 0);
            if (phase != KnappingBatch.State.CRAFTING) batch.collecting(0);
            if (phase == KnappingBatch.State.REOPENING) batch.collected(1);
            batch.stop(); batch.reopened(2); batch.collected(2); batch.collecting(2);
            check(!batch.running() && batch.state() == KnappingBatch.State.STOPPED, "Manual stop prevents every phase from resuming");
        }
        for (int invalid : new int[] {-1, 0, 1, 65, Integer.MAX_VALUE}) {
            boolean rejected = false;
            try { new KnappingBatch(invalid, 0); } catch (IllegalArgumentException expected) { rejected = true; }
            check(rejected, "Batch requests are explicitly bounded to 2–64 crafts");
        }
    }

    private static void layout() {
        for (int width = 1; width <= 900; width += 13) {
            for (int height = 1; height <= 600; height += 17) {
                var layout = KnappingLayout.of(width, height);
                within(layout.panel(), width, height);
                if (layout.compact()) continue;
                for (var rect : List.of(layout.search(), layout.previous(), layout.next(), layout.start(), layout.close(), layout.less(), layout.more())) within(rect, width, height);
                for (int row = 0; row < layout.rows(); row++) within(layout.row(row), width, height);
                check(layout.start().y() > layout.previous().y() + 50, "Status and consumption have space before start");
                check(layout.close().x() >= layout.start().x() + layout.start().width(), "Action buttons never overlap");
                check(layout.less().y() > layout.previous().y() + 18 && layout.less().y() + layout.less().height() < layout.start().y(), "Batch count controls never overlap paging or start");
            }
        }
        var rect = KnappingLayout.helper(12, 34);
        check(rect.x() >= 124 && rect.y() >= 106 && rect.x() + rect.width() <= 182 && rect.y() + rect.height() <= 126,
                "Helper fits the unused region below output, above inventory");
        check(rect.contains(rect.x(), rect.y()) && !rect.contains(rect.x() + rect.width(), rect.y()), "Hit geometry uses exclusive right edge");
        for (int[] size : new int[][] {{320, 180}, {427, 240}, {640, 360}, {960, 540}}) {
            var nativeUi = KnappingLayout.of(size[0], size[1]);
            check(!nativeUi.compact(), "Common Minecraft GUI sizes retain native controls");
            check(nativeUi.row(nativeUi.rows() - 1).y() + nativeUi.row(0).height() <= nativeUi.previous().y(), "Recipe buttons never overlap pagination");
            check(nativeUi.search().y() + nativeUi.search().height() < nativeUi.rowsTop(), "Native search stays clear of recipe buttons");
        }
    }

    private static void within(KnappingLayout.Rect rect, int width, int height) {
        check(rect.x() >= 0 && rect.y() >= 0 && rect.width() >= 0 && rect.height() >= 0
                && rect.x() + rect.width() <= width && rect.y() + rect.height() <= height, "Layout stays in the native viewport");
    }
}
