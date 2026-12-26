package mc.basalt.client.system.modules.ai;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Production survey state-machine checks with immutable observations, no Minecraft world or model. */
public final class AISurveyTests {
    private static int checks;
    private static final Vec3 ORIGIN = new Vec3(0.5, 64, 0.5);
    private AISurveyTests() { }
    public static void main(String[] args) { System.out.println("AI survey checks passed: " + run()); }
    static int run() {
        checks = 0;
        bounds(); completion(); skipping(); interruption(); budgets(); validation();
        return checks;
    }

    private static void bounds() {
        check(!AISurveyTask.arrived(new Vec3(0, 0, 1.8)), "Normal navigation stopping distance cannot falsely finish a survey leg");
        check(AISurveyTask.arrived(new Vec3(.79, .6, 0)), "Survey observer and account executor use the same horizontal and height tolerances");
        check(!AISurveyTask.arrived(new Vec3(.81, 0, 0)) && !AISurveyTask.arrived(new Vec3(0, .61, 0)), "Survey arrival rejects out-of-range horizontal and vertical positions");
        for (int radius = 4; radius <= 12; radius++) for (int count = 1; count <= 8; count++) {
            Set<AISurveyTask.Offset> points = new HashSet<>();
            for (int index = 0; index < count; index++) {
                var point = AISurveyTask.offset(radius, count, index);
                check(points.add(point) && (point.x() != 0 || point.z() != 0), "Each finite compass point is distinct from the start and other points");
                check(point.equals(AISurveyTask.offset(radius, count, index)), "The same survey request is deterministic");
                for (double dx : new double[] {-0.499, 0.499}) for (double dz : new double[] {-0.499, 0.499})
                    check(Math.pow(point.x() + dx, 2) + Math.pow(point.z() + dz, 2) + 1 < radius * radius, "Waypoint remains inside the sphere for fractional starts and one-block height changes");
            }
        }
    }

    private static void completion() {
        for (int count = 1; count <= 8; count++) {
            var script = script(count);
            int navigations = 0;
            for (int index = 0; index < count; index++) {
                var request = script.request(ORIGIN);
                check(request.survey().waypoint() == index && request.survey().phase() == AISurveyTask.Phase.TRAVELLING, "Only the next fixed waypoint is requested");
                var point = point(index, count);
                var moving = script.next(report("moving", point, "navigate"));
                check(!moving.terminal() && moving.action().type().equals("navigate"), "The survey actually executes a safe navigation step"); navigations++;
                script.actionFinished("navigate");
                check(script.toJson().get("surveyed").getAsInt() == index, "Navigation completion alone never counts an inspection");
                var arrived = script.next(report("arrived", point, null));
                check(arrived.action().type().equals("wait") && arrived.action().ticks() == 10, "Arrival schedules a bounded observation wait");
                script.actionFinished("wait");
                var observation = new AISurveyTask.Report("surveyed", List.of("shared-ore", "ore-" + index), List.of("shared-drop"));
                var surveyed = script.next(report(point, observation));
                check(!surveyed.terminal() && script.toJson().get("surveyed").getAsInt() == index + 1, "Only the fresh post-wait survey result counts");
                script.actionFinished("wait");
            }
            check(script.returning() && script.request(ORIGIN).survey().phase() == AISurveyTask.Phase.RETURNING, "Completing the configured points begins a real return leg");
            var home = new AIScriptTask.Target(0, 64, 0, 0, "survey:home");
            check(script.next(report("moving", home, "navigate")).action().type().equals("navigate"), "Return uses the existing safe navigation executor");
            script.actionFinished("navigate");
            var done = script.next(report("home", home, null));
            check(done.terminal() && done.successful() && done.action() == null && navigations == count, "Survey terminates after both visits and a confirmed return");
            check(script.toJson().get("visibleOres").getAsInt() == count + 1 && script.toJson().get("visibleDrops").getAsInt() == 1, "Repeated sightings are deduplicated, not exaggerated as fresh resources");
            check(script.next(report("moving", home, "navigate")) == done, "Terminal surveys never restart or emit late actions");
        }
    }

    private static void skipping() {
        var script = script(4);
        for (int index = 0; index < 4; index++) check(!script.next(report("skipped", null, null)).terminal(), "Unreachable initial waypoints are skipped once");
        check(script.returning() && script.toJson().get("skipped").getAsInt() == 4, "Skipping has a fixed finite bound");
        var done = script.next(report("home", new AIScriptTask.Target(0, 64, 0, 0, "survey:home"), null));
        check(done.terminal() && !done.successful() && script.toJson().get("quantity").getAsInt() == 0, "A survey with no reachable points reports no successful inspection");
        var changed = script(1); var point = point(0, 1);
        changed.next(report("moving", point, "navigate"));
        check(changed.next(report("skipped", null, null)).terminal(), "A route that changes mid-leg stops instead of silently skipping a stranded actor");
        var mixed = script(2);
        mixed.next(report("skipped", null, null));
        check(mixed.request(ORIGIN).survey().waypoint() == 1, "A skipped point advances the route, not the successful inspection count");
        point = point(1, 2);
        mixed.next(report("moving", point, "navigate")); mixed.actionFinished("navigate");
        mixed.next(report("arrived", point, null)); mixed.actionFinished("wait");
        mixed.next(report(point, AISurveyTask.Report.event("surveyed")));
        var home = new AIScriptTask.Target(0, 64, 0, 0, "survey:home");
        var partial = mixed.next(report("home", home, null));
        check(partial.terminal() && partial.successful() && mixed.toJson().get("quantity").getAsInt() == 1
                && mixed.toJson().get("skipped").getAsInt() == 1, "Partial reachable coverage terminates honestly with a separate skipped-point count");
    }

    private static void interruption() {
        var script = script(1); var point = point(0, 1);
        script.next(report("moving", point, "navigate")); script.interrupted();
        check(script.request(ORIGIN).target().equals(point) && script.toJson().get("surveyed").getAsInt() == 0, "Pause preserves the waypoint without inventing completed work");
        script.next(report("arrived", point, null)); script.actionFinished("wait"); script.interrupted();
        var sample = report(point, new AISurveyTask.Report("surveyed", List.of("ore"), List.of()));
        check(script.next(sample).action().ticks() == 10 && script.toJson().get("surveyed").getAsInt() == 0, "Interrupted inspection requires a new completed wait and fresh observation");
        script.actionFinished("wait"); script.next(sample);
        check(script.toJson().get("surveyed").getAsInt() == 1 && script.returning(), "The resumed inspection counts exactly once");
    }

    private static void budgets() {
        var script = script(1); var point = point(0, 1);
        for (int index = 0; index < 12; index++) check(!script.next(report("moving", point, "navigate")).terminal(), "Per-waypoint navigation attempts have a fixed budget");
        check(script.next(report("moving", point, "navigate")).terminal(), "Stalled navigation cannot loop forever");
        script = script(1); script.next(report("arrived", point, null));
        AIScriptTask.Decision decision = null;
        for (int index = 0; index < 40 && (decision == null || !decision.terminal()); index++) decision = script.next(report(point, AISurveyTask.Report.event("surveyed")));
        check(decision != null && decision.terminal() && !decision.successful(), "Missing executor completions also exhaust a total action budget");
        script = script(1);
        var cancelled = script.next(AIScriptTask.Sample.blocked("danger"));
        check(cancelled.terminal() && !cancelled.successful() && cancelled.action() == null, "Unsafe or cancelled observation releases the survey without an action");
        check(script.next(report("moving", point, "navigate")) == cancelled, "Late work cannot restart a cancelled survey");
    }

    private static void validation() {
        for (String unsafe : List.of("mine", "collect", "script_dig", "attack", "place"))
            check(script(1).next(report("moving", point(0, 1), unsafe)).terminal(), "Survey never expands its action permissions: " + unsafe);
        check(script(1).next(report("home", null, null)).terminal(), "A premature home report is rejected");
        check(script(1).next(new AIScriptTask.Sample(AIScriptTask.State.EMPTY, null, null, 0, "")).terminal(), "An ordinary collection observation cannot finish a survey successfully");
        check(script(1).next(report("invented", null, null)).terminal(), "Unknown observations fail closed");
        check(script(2).next(report("moving", point(1, 2), "navigate")).terminal(), "A stale or future waypoint cannot replace the current route point");
        var mutable = new ArrayList<>(List.of("ore"));
        var immutable = new AISurveyTask.Report("surveyed", mutable, List.of());
        mutable.clear(); check(immutable.visibleOres().size() == 1, "Cross-thread survey reports copy mutable input lists");
        try { immutable.visibleOres().clear(); throw new AssertionError("Mutable survey report"); }
        catch (UnsupportedOperationException expected) { check(true, "Cross-thread report lists are immutable"); }
        try { new AISurveyTask.Report("surveyed", Collections.nCopies(65, "ore"), List.of()); throw new AssertionError("Unbounded survey report"); }
        catch (IllegalArgumentException expected) { check(true, "Resource sightings have a fixed per-point bound"); }
        for (int[] invalid : new int[][] {{3, 1, 30}, {13, 1, 30}, {8, 0, 30}, {8, 9, 30}, {8, 1, 29}, {8, 1, 1801}}) {
            try { new AIScriptTask.Config("survey_area", invalid[0], invalid[1], invalid[2]); throw new AssertionError("Unbounded survey accepted"); }
            catch (IllegalArgumentException expected) { check(true, "Production survey config uses catalog ranges"); }
        }
    }

    private static AIScriptTask script(int count) { return new AIScriptTask(new AIScriptTask.Config("survey_area", 8, count, 300)); }
    private static AIScriptTask.Target point(int index, int count) {
        var offset = AISurveyTask.offset(8, count, index);
        return new AIScriptTask.Target(offset.x(), 64, offset.z(), 0, "survey:" + index);
    }
    private static AIScriptTask.Sample report(String event, AIScriptTask.Target target, String type) {
        var action = type == null ? null : AIScriptTask.action(type, 0, 0, 0, target.x(), target.y(), target.z(), 0, 0);
        return new AIScriptTask.Sample(AIScriptTask.State.READY, target, action, 0, "", null, AISurveyTask.Report.event(event));
    }
    private static AIScriptTask.Sample report(AIScriptTask.Target target, AISurveyTask.Report report) { return new AIScriptTask.Sample(AIScriptTask.State.READY, target, null, 0, "", null, report); }
    private static void check(boolean pass, String message) { if (!pass) throw new AssertionError(message); checks++; }
}
