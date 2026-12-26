package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Finite, world-independent survey state; the account's observer supplies all terrain evidence. */
public final class AISurveyTask {
    public enum Phase { TRAVELLING, INSPECTING, RETURNING }
    public record View(Phase phase, int waypoint) { }
    public record Report(String event, List<String> visibleOres, List<String> visibleDrops) {
        public Report {
            if (event == null || visibleOres == null || visibleDrops == null || visibleOres.size() > 64 || visibleDrops.size() > 64)
                throw new IllegalArgumentException("Invalid bounded survey report");
            visibleOres = List.copyOf(visibleOres); visibleDrops = List.copyOf(visibleDrops);
        }
        static Report event(String event) { return new Report(event, List.of(), List.of()); }
    }
    public record Offset(int x, int z) { }
    private static final int[][] COMPASS = {{0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}};

    private final AIScriptTask.Config config;
    private final Set<String> ores = new LinkedHashSet<>(), drops = new LinkedHashSet<>();
    private Phase phase = Phase.TRAVELLING;
    private AIScriptTask.Target target;
    private int waypoint, surveyed, skipped, attempts, actions;
    private boolean inspectionWaitFinished;
    private AIScriptTask.Decision terminal;

    AISurveyTask(AIScriptTask.Config config) { this.config = config; }
    /** Observer and account executors must agree, or a successful navigation can never finish a visit. */
    public static boolean arrived(Vec3 delta) { return delta.horizontalDistanceSqr() <= 0.64 && Math.abs(delta.y) <= 0.6; }
    AIScriptTask.Request request(Vec3 origin) { return new AIScriptTask.Request(config, origin, target, null, null, new View(phase, waypoint)); }
    void finished(String type) { if (phase == Phase.INSPECTING && type.equals("wait")) inspectionWaitFinished = true; }
    void interrupted() { inspectionWaitFinished = false; }
    boolean returning() { return phase == Phase.RETURNING; }

    /** Compass offsets stay two blocks inside the work boundary, including fractional starts. */
    public static Offset offset(int radius, int count, int index) {
        AIScriptCatalog.Definition definition = AIScriptCatalog.require("survey_area");
        definition.parameter("radius").validate(radius); definition.parameter("limit").validate(count);
        if (index < 0 || index >= count) throw new IllegalArgumentException("Invalid survey waypoint");
        int[] direction = COMPASS[index * COMPASS.length / count];
        int distance = radius - 2;
        if (direction[0] != 0 && direction[1] != 0) distance = (int) Math.floor(distance / Math.sqrt(2));
        return new Offset(direction[0] * distance, direction[1] * distance);
    }

    AIScriptTask.Decision next(AIScriptTask.Sample sample) {
        if (terminal != null) return terminal;
        if (sample.state() == AIScriptTask.State.BLOCKED) return end(false, sample.message());
        Report report = sample.survey();
        if (sample.state() != AIScriptTask.State.READY || report == null) return end(false, "巡查观察无效；安全停止。");
        switch (report.event()) {
            case "home" -> {
                if (phase != Phase.RETURNING || !matches(sample.target()) || target != null && !target.equals(sample.target()))
                    return end(false, "巡查返程阶段不匹配；安全停止。");
                return end(surveyed > 0, surveyed > 0 ? "巡查结束，已返回起点附近。" : "没有可安全到达的巡查点；未离开起点。");
            }
            case "skipped" -> {
                if (phase != Phase.TRAVELLING || target != null) return end(false, "巡查路线已变化；安全停止。");
                skipped++; advance(); return waitStep(1);
            }
            case "arrived" -> {
                if (phase != Phase.TRAVELLING || !matches(sample.target()) || target != null && !target.equals(sample.target()))
                    return end(false, "巡查点确认无效；安全停止。");
                target = sample.target(); phase = Phase.INSPECTING; attempts = 0; inspectionWaitFinished = false;
                return waitStep(10);
            }
            case "surveyed" -> {
                if (phase != Phase.INSPECTING || target == null || !target.equals(sample.target())) return end(false, "巡查结果与当前位置不匹配；安全停止。");
                if (!inspectionWaitFinished) return waitStep(10);
                ores.addAll(report.visibleOres()); drops.addAll(report.visibleDrops()); surveyed++; advance();
                return waitStep(1);
            }
            case "moving" -> {
                var action = sample.action();
                if (phase == Phase.INSPECTING || !matches(sample.target()) || action == null || !action.type().equals("navigate")
                        || action.targetX() != sample.target().x() || action.targetY() != sample.target().y() || action.targetZ() != sample.target().z())
                    return end(false, "巡查只允许经确认的安全行走；已停止。");
                if (target != null && !target.equals(sample.target())) return end(false, "巡查目标意外变化；安全停止。");
                if (++attempts > 12) return end(false, "同一巡查点多次未到达；已停止，避免反复寻路。");
                target = sample.target(); return act(action);
            }
            default -> { return end(false, "未知巡查观察；安全停止。"); }
        }
    }

    private void advance() {
        waypoint++; target = null; attempts = 0; inspectionWaitFinished = false;
        phase = waypoint >= config.limit() ? Phase.RETURNING : Phase.TRAVELLING;
    }
    private boolean matches(AIScriptTask.Target candidate) {
        return candidate != null && candidate.entityId() == 0 && (phase == Phase.RETURNING ? "survey:home" : "survey:" + waypoint).equals(candidate.identity());
    }
    private AIScriptTask.Decision waitStep(int ticks) { return act(AIScriptTask.action("wait", ticks, 0, 0, 0, 0, 0, 0, 0)); }
    private AIScriptTask.Decision act(AIControlService.PlannedAction action) {
        if (++actions > (config.limit() + 1) * 16) return end(false, "巡查达到固定动作预算；安全停止。");
        return new AIScriptTask.Decision(action, false, false, progress());
    }
    private AIScriptTask.Decision end(boolean success, String reason) {
        terminal = new AIScriptTask.Decision(null, true, success, reason + " " + progress());
        return terminal;
    }
    private String label() { return switch (phase) { case TRAVELLING -> "前往巡查点"; case INSPECTING -> "观察周围"; case RETURNING -> "返回起点"; }; }
    private String progress() { return label() + " · 已巡查 " + surveyed + "/" + config.limit() + " · 跳过 " + skipped + " · 可见矿石 " + ores.size() + " 处 / 掉落物 " + drops.size() + " 组"; }
    JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("kind", config.kind()); json.addProperty("radius", config.radius()); json.addProperty("limit", config.limit()); json.addProperty("seconds", config.seconds());
        json.addProperty("quantity", surveyed); json.addProperty("surveyed", surveyed); json.addProperty("skipped", skipped);
        json.addProperty("visibleOres", ores.size()); json.addProperty("visibleDrops", drops.size());
        json.addProperty("phase", phase.name().toLowerCase(java.util.Locale.ROOT)); json.addProperty("phaseLabel", label());
        if (target != null) json.addProperty("target", target.x() + ", " + target.y() + ", " + target.z());
        return json;
    }
}
