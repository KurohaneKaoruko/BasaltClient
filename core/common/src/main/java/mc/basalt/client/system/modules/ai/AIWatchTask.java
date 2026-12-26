package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Wait at a collection point, visit drops and return between batches. */
final class AIWatchTask {
    private final AIScriptTask.Config config;
    private AIScriptTask.Target target;
    private int previous = -1, collected, attempts, idle, trips;
    private boolean returning, pickupSent, settled;
    private AIScriptTask.Decision terminal;

    AIWatchTask(AIScriptTask.Config config) { this.config = config; }
    boolean returning() { return returning; }
    AIScriptTask.Request request(Vec3 origin) {
        if (returning) {
            BlockPos home = BlockPos.containing(origin);
            target = new AIScriptTask.Target(home.getX(), home.getY(), home.getZ(), 0, "watch:home");
        }
        return new AIScriptTask.Request(config, origin, target, null);
    }
    void finished(String type) {
        if ("collect".equals(type)) pickupSent = true;
        if (pickupSent && "wait".equals(type)) settled = true;
    }
    void interrupted() {
        previous = -1;
        pickupSent = settled = false;
    }
    AIScriptTask.Decision next(AIScriptTask.Sample sample) {
        if (terminal != null) return terminal;
        if (sample.state() == AIScriptTask.State.BLOCKED) return end(false, sample.message());
        if (previous >= 0) collected += Math.max(0, sample.items() - previous);
        previous = sample.items();
        if (returning) {
            if (target == null || !target.equals(sample.target())) return end(false, "守候点已变化。");
            if (sample.state() == AIScriptTask.State.HOME) {
                target = null;
                returning = false;
                attempts = 0;
                trips++;
                if (collected >= config.limit()) return end(true, "已完成拾取并返回守候点。");
                return waitStep(10);
            }
            var move = sample.action();
            if (sample.state() != AIScriptTask.State.READY || move == null || !move.type().equals("navigate")
                    || move.targetX() != target.x() || move.targetY() != target.y() || move.targetZ() != target.z()
                    || ++attempts > 4) return end(false, "未能安全返回守候点。");
            return act(move);
        }
        if (collected >= config.limit() || sample.state() == AIScriptTask.State.EMPTY) {
            target = null;
            returning = true;
            pickupSent = settled = false;
            attempts = 0;
            return waitStep(1);
        }
        if (sample.state() == AIScriptTask.State.HOME && target == null) return waitStep(Math.min(60, 10 * ++idle));
        idle = 0;
        if (pickupSent && !settled) return waitStep(5);
        if (sample.state() == AIScriptTask.State.MISSING) {
            target = null;
            pickupSent = settled = false;
            attempts = 0;
            return waitStep(2);
        }
        var drop = sample.target();
        var action = sample.action();
        if (settled || sample.state() != AIScriptTask.State.READY || drop == null || !drop.item() || action == null
                || target != null && !target.identity().equals(drop.identity()) || ++attempts > 12
                || !(action.type().equals("navigate") || action.type().equals("collect") && action.entityId() == drop.entityId()))
            return end(false, "掉落物变化或未能确认拾取，已停止。");
        target = drop;
        return act(action);
    }
    private AIScriptTask.Decision waitStep(int ticks) { return act(AIScriptTask.action("wait", ticks, 0, 0, 0, 0, 0, 0, 0)); }
    private AIScriptTask.Decision act(AIControlService.PlannedAction action) {
        return new AIScriptTask.Decision(action, false, false, progress());
    }
    private AIScriptTask.Decision end(boolean success, String reason) {
        return terminal = new AIScriptTask.Decision(null, true, success, reason + " " + progress());
    }
    private String progress() { return "背包新增 " + collected + "/" + config.limit() + " 件，已返程 " + trips + " 次。"; }
    JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("kind", config.kind()); json.addProperty("radius", config.radius());
        json.addProperty("limit", config.limit()); json.addProperty("seconds", config.seconds());
        json.addProperty("quantity", collected); json.addProperty("collected", collected); json.addProperty("returns", trips);
        json.addProperty("phase", returning ? "returning" : target == null ? "waiting" : "collecting");
        json.addProperty("phaseLabel", returning ? "返回守候点" : target == null ? "等待掉落物" : "拾取掉落物");
        if (target != null) json.addProperty("target", target.x() + ", " + target.y() + ", " + target.z());
        return json;
    }
}
