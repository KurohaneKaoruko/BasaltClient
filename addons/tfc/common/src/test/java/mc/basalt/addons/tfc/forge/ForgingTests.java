package mc.basalt.addons.tfc.forge;

import java.util.ArrayList;
import java.util.List;

/** Runs with no Minecraft world; the adapters are compiled against the actual upstream mod. */
public final class ForgingTests {
    private static int checks;
    private static final List<ForgeRule> PICKAXE = List.of(ForgeRule.parse("HIT_LAST"), ForgeRule.parse("DRAW_NOT_LAST"), ForgeRule.parse("PUNCH_NOT_LAST"));

    public static void main(String[] args) {
        rules(); paths(); controller();
        System.out.println("TFC forging checks passed: " + checks);
        mc.basalt.addons.tfc.knapping.KnappingTests.run();
        mc.basalt.addons.tfc.station.StationTests.run();
    }

    private static ForgeSnapshot state(Object owner, int work, int target, int history, int total, List<ForgeRule> rules) {
        return new ForgeSnapshot(owner, work, target, history, total, 150, 0, rules);
    }

    private static ForgeSnapshot step(ForgeSnapshot before, ForgeAction action) {
        return new ForgeSnapshot(before.context(), before.work() + action.movement(), before.target(),
                ForgeSnapshot.append(before.history(), action), before.total() + 1, before.limit(), before.tolerance(), before.rules());
    }

    private static void rules() {
        int history = 0;
        for (ForgeAction action : List.of(ForgeAction.DRAW, ForgeAction.PUNCH, ForgeAction.HIT_HARD)) history = ForgeSnapshot.append(history, action);
        check(PICKAXE.stream().allMatch(rule -> rule.matches(encode(ForgeAction.DRAW, ForgeAction.PUNCH, ForgeAction.HIT_HARD))), "All hit strengths satisfy HIT");
        check(ForgeRule.parse("DRAW_THIRD_LAST").matches(history), "Third-last rule");
        check(ForgeRule.parse("PUNCH_SECOND_LAST").matches(history), "Second-last rule");
        check(!ForgeRule.parse("HIT_NOT_LAST").matches(history), "Not-last excludes the last action");
        check(!ForgeRule.parse("DRAW_LAST").matches(history), "Last is positional");
        check(!ForgeRule.parse("HIT_ANY").matches(0), "Missing history does not match a hit");
        check(!ForgeRule.parse("DRAW_ANY").matches(ForgeSnapshot.append(history, ForgeAction.BEND)), "Only the last three actions matter");
    }

    private static int encode(ForgeAction... actions) {
        int history = 0;
        for (ForgeAction action : actions) history = ForgeSnapshot.append(history, action);
        return history;
    }

    private static void paths() {
        for (int target = 40; target <= 113; target++) {
            for (List<ForgeRule> rules : List.of(PICKAXE, List.of(ForgeRule.parse("BEND_LAST")),
                    List.of(ForgeRule.parse("SHRINK_THIRD_LAST"), ForgeRule.parse("HIT_SECOND_LAST"), ForgeRule.parse("HIT_LAST")))) {
                ForgeSnapshot current = state("anvil", 0, target, 0, 0, rules);
                List<ForgeAction> path = ForgePlanner.solve(current).orElseThrow();
                check(!path.isEmpty() && path.get(0).movement() > 0, "Fresh material is not struck off the left edge");
                for (ForgeAction action : path) {
                    current = step(current, action);
                    check(current.work() >= 0 && current.work() <= 150, "Every intermediate work value stays inside the safe bar");
                }
                check(current.complete(current.work(), current.history()), "Rules and exact target are both satisfied");
            }
        }
        var existing = state("existing", 58, 60, encode(ForgeAction.DRAW, ForgeAction.HIT_LIGHT), 12, List.of(ForgeRule.parse("PUNCH_LAST")));
        check(ForgePlanner.solve(existing).orElseThrow().equals(List.of(ForgeAction.PUNCH)), "Shortest continuation preserves existing work history");
        var tolerant = new ForgeSnapshot("tolerant", 58, 61, 0, 0, 150, 1, List.of(ForgeRule.parse("PUNCH_LAST")));
        check(ForgePlanner.solve(tolerant).orElseThrow().equals(List.of(ForgeAction.PUNCH)), "Server-configured work tolerance participates in optimization");
        var impossible = state("impossible", 50, 60, 0, 0, List.of(ForgeRule.parse("DRAW_LAST"), ForgeRule.parse("PUNCH_LAST")));
        check(ForgePlanner.solve(impossible).isEmpty(), "Conflicting datapack rules stop safely");
        // Independent enumeration establishes minimality for short paths, including arbitrary prior history.
        for (int start : new int[]{1, 20, 147}) {
            for (int target : new int[]{2, 21, 148}) {
                var input = state("proof", start, target, encode(ForgeAction.DRAW, ForgeAction.HIT_MEDIUM), 7, List.of(ForgeRule.parse("PUNCH_LAST")));
                List<ForgeAction> path = ForgePlanner.solve(input).orElseThrow();
                check(!reachable(input, path.size() - 1), "No shorter legal path exists (independent exhaustive enumeration)");
            }
        }
    }

    private static boolean reachable(ForgeSnapshot state, int remaining) {
        if (state.complete(state.work(), state.history())) return true;
        if (remaining <= 0) return false;
        for (ForgeAction action : ForgeAction.values()) {
            int work = state.work() + action.movement();
            if (work >= 0 && work <= 150 && reachable(step(state, action), remaining - 1)) return true;
        }
        return false;
    }

    private static void controller() {
        ForgeController controller = new ForgeController();
        ForgeSnapshot initial = state("menu1", 0, 60, 0, 0, PICKAXE);
        ForgeAction first = controller.next(initial, 0, 2);
        check(first != null, "Ready menu starts a plan");
        check(controller.next(initial, 5, 2) == null, "No duplicate click without a server acknowledgement");
        ForgeSnapshot confirmed = step(initial, first);
        check(controller.next(confirmed, 6, 2) != null, "Exactly one acknowledged step allows the next request");
        controller.reset();
        first = controller.next(initial, 10, 2);
        check(controller.next(initial, 110, 2) == null, "Timeout sends no retry");
        check(controller.next(step(initial, first), 111, 2) == null, "A stalled menu stays stopped even after a late response");
        check(controller.next(state("menu2", 0, 60, 0, 0, PICKAXE), 112, 2) != null, "Reopening the menu permits explicit recovery");
        controller.reset();
        first = controller.next(initial, 0, 10);
        check(controller.next(step(initial, first), 1, 10) == null, "Configured click delay is respected");
        check(controller.next(step(initial, first), 10, 10) != null, "Acknowledgement and delay are both required");
        controller.reset();
        first = controller.next(initial, 0, 1);
        ForgeSnapshot response = step(initial, first);
        var changedTarget = new ForgeSnapshot(response.context(), response.work(), 61, response.history(), response.total(), 150, 0, PICKAXE);
        check(!changedTarget.acknowledged(initial, first), "A concurrent target change invalidates the pending plan");
        check(continuation(controller, changedTarget, 1).equals(ForgePlanner.solve(changedTarget).orElseThrow()), "Changed target follows a fresh shortest continuation");
        controller.reset();
        first = controller.next(initial, 0, 1);
        response = step(initial, first);
        var changedRules = new ForgeSnapshot(response.context(), response.work(), response.target(), response.history(), response.total(), 150, 1, List.of(ForgeRule.parse("PUNCH_LAST")));
        check(!changedRules.acknowledged(initial, first), "Rule or tolerance changes cannot acknowledge an obsolete plan");
        check(continuation(controller, changedRules, 1).equals(ForgePlanner.solve(changedRules).orElseThrow()), "Changed rules and tolerance trigger replanning");
        controller.reset();
        controller.next(initial, 0, 1);
        var manual = state("menu1", 35, 60, encode(ForgeAction.PUNCH, ForgeAction.BEND), 9, PICKAXE);
        check(continuation(controller, manual, 1).equals(ForgePlanner.solve(manual).orElseThrow()), "Manual work replaces a stale continuation");
        for (Object context : List.of("new-material", "new-player", "new-world", "new-menu")) {
            controller.next(initial, 0, 1);
            var replacement = state(context, 0, 60, 0, 0, PICKAXE);
            check(continuation(controller, replacement, 1).equals(ForgePlanner.solve(replacement).orElseThrow()), "A new material, player, world or menu cannot reuse pending work");
        }
        controller.reset();
        check(controller.next(initial, 0, 1) == first, "Disabling and re-enabling resets confirmation state");
    }

    private static List<ForgeAction> continuation(ForgeController controller, ForgeSnapshot state, long tick) {
        List<ForgeAction> result = new ArrayList<>();
        while (!state.complete(state.work(), state.history())) {
            ForgeAction action = controller.next(state, tick++, 1);
            if (action == null || result.size() >= 100) throw new AssertionError("Controller failed to make confirmed progress");
            result.add(action);
            state = step(state, action);
        }
        check(controller.next(state, tick, 1) == null, "Completed work never sends an extra action");
        return List.copyOf(result);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
