package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;
import net.minecraft.world.phys.Vec3;

/** Tracks a single mob by UUID. Loss of visibility, despawn and death are distinct events. */
final class AIDefendTask {
    private final AIScriptTask.Config config;
    private AIScriptTask.Target target;
    private boolean attacked, pendingAttack;
    private int defeated, attempts, idle;
    private AIScriptTask.Decision terminal;

    AIDefendTask(AIScriptTask.Config config) { this.config = config; }
    AIScriptTask.Request request(Vec3 origin) { return new AIScriptTask.Request(config, origin, target, null); }
    void finished(String type) {
        if (pendingAttack && "attack".equals(type)) attacked = true;
        pendingAttack = false;
    }
    void interrupted() { attacked = pendingAttack = false; }

    AIScriptTask.Decision next(AIScriptTask.Sample sample) {
        if (terminal != null) return terminal;
        if (sample.state() == AIScriptTask.State.BLOCKED) return end(false, sample.message());
        var observed = sample.target();
        boolean same = target != null && observed != null && target.identity().equals(observed.identity());
        if (sample.state() == AIScriptTask.State.DEAD || sample.state() == AIScriptTask.State.MISSING) {
            if (same && attacked && sample.state() == AIScriptTask.State.DEAD) defeated++;
            target = null;
            interrupted();
            attempts = 0;
            if (defeated >= config.limit()) return end(true, "已达到防守目标。");
            return waitStep(4);
        }
        if (sample.state() == AIScriptTask.State.EMPTY && target == null) return waitStep(Math.min(20, ++idle * 5));
        idle = 0;
        var action = sample.action();
        if (sample.state() != AIScriptTask.State.READY || observed == null || !observed.enemy() || action == null
                || target != null && !same) return end(false, "防守目标发生变化，已停止。");
        boolean allowed = switch (action.type()) {
            case "look", "navigate", "wait", "select_hotbar" -> true;
            case "attack" -> action.entityId() == observed.entityId() && observed.identity().equals(action.itemId());
            default -> false;
        };
        if (!allowed || ++attempts > 64) return end(false, "防守动作无效或同一目标持续无法处理，已停止。");
        target = observed;
        pendingAttack = action.type().equals("attack");
        return new AIScriptTask.Decision(action, false, false, progress());
    }
    private AIScriptTask.Decision waitStep(int ticks) {
        return new AIScriptTask.Decision(AIScriptTask.action("wait", ticks, 0, 0, 0, 0, 0, 0, 0), false, false, progress());
    }
    private AIScriptTask.Decision end(boolean success, String reason) {
        return terminal = new AIScriptTask.Decision(null, true, success, reason + " " + progress());
    }
    private String progress() { return "已确认击退 " + defeated + "/" + config.limit() + " 个敌对生物。"; }
    JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("kind", config.kind()); json.addProperty("radius", config.radius());
        json.addProperty("limit", config.limit()); json.addProperty("seconds", config.seconds());
        json.addProperty("quantity", defeated); json.addProperty("defeated", defeated);
        json.addProperty("phase", target == null ? "scanning" : "engaging");
        json.addProperty("phaseLabel", target == null ? "守候敌对生物" : "跟踪敌对目标");
        if (target != null) json.addProperty("target", target.x() + ", " + target.y() + ", " + target.z());
        return json;
    }
}
