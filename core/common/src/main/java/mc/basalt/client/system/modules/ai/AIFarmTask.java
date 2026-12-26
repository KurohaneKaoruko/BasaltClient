package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;
import net.minecraft.world.phys.Vec3;

/** One plot at a time. A completed interaction can still be rolled back by the server. */
final class AIFarmTask {
    enum Phase { HARVEST, VERIFY_HARVEST, PLANT, VERIFY_PLANT }
    private final AIScriptTask.Config config;
    private AIScriptTask.Target target;
    private Phase phase;
    private String pending = "";
    private int harvested, planted, attempts;
    private boolean settled;
    private AIScriptTask.Decision terminal;

    AIFarmTask(AIScriptTask.Config config) {
        this.config = config;
        phase = config.sow() ? Phase.PLANT : Phase.HARVEST;
    }

    AIScriptTask.Request request(Vec3 origin) {
        return new AIScriptTask.Request(config, origin, target, null, null, null, phase);
    }

    void finished(String type) {
        if (!pending.equals(type)) return;
        if ("script_harvest".equals(type)) phase = Phase.VERIFY_HARVEST;
        if ("script_replant".equals(type)) phase = Phase.VERIFY_PLANT;
        settled = "wait".equals(type);
        pending = "";
    }

    void interrupted() {
        // An instant break/use may already have reached the server. Never send it again blindly.
        if (pending.startsWith("script_")) finished(pending);
        pending = "";
        settled = false;
    }

    AIScriptTask.Decision next(AIScriptTask.Sample sample) {
        if (terminal != null) return terminal;
        if (sample.state() == AIScriptTask.State.BLOCKED) return end(false, sample.message());
        if (target != null && !target.equals(sample.target())) return end(false, "农田位置或种类发生变化，已停止。");
        if (phase == Phase.VERIFY_HARVEST || phase == Phase.VERIFY_PLANT) {
            if (!settled) return waitStep(10);
            if (phase == Phase.VERIFY_HARVEST) {
                if (sample.state() != AIScriptTask.State.AIR) return end(false, "未确认收获，已停止以免重复破坏。");
                harvested++;
                phase = Phase.PLANT;
            } else {
                if (sample.state() != AIScriptTask.State.SEEDLING) return end(false, "原位置未确认同种幼苗，已停止。");
                planted++;
                target = null;
                attempts = 0;
                if (planted >= config.limit()) return end(true, "已达到种植目标。");
                phase = config.sow() ? Phase.PLANT : Phase.HARVEST;
            }
            return waitStep(1);
        }
        if (sample.state() == AIScriptTask.State.EMPTY && target == null)
            return end(true, config.sow() ? "没有更多可安全播种的空耕地。" : "没有更多可安全收获的成熟作物。");
        var action = sample.action();
        var plot = sample.target();
        if (sample.state() != AIScriptTask.State.READY || plot == null || !plot.farm() || action == null)
            return end(false, "耕地或作物已变化，已停止。");
        boolean allowed = switch (action.type()) {
            case "select_hotbar" -> action.sourceSlot() >= 0 && action.sourceSlot() < 9;
            case "navigate", "look" -> true;
            case "script_harvest", "script_replant" -> config.allowsSpecial(action.type())
                    && (phase == Phase.HARVEST) == action.type().equals("script_harvest")
                    && plot.x() == action.targetX() && plot.y() == action.targetY() && plot.z() == action.targetZ()
                    && plot.identity().equals("farm:" + action.itemId());
            default -> false;
        };
        if (!allowed || ++attempts > 18) return end(false, "农田动作不匹配或多次未能完成，已停止。");
        target = plot;
        return act(action);
    }

    private AIScriptTask.Decision waitStep(int ticks) {
        return act(AIScriptTask.action("wait", ticks, 0, 0, 0, 0, 0, 0, 0));
    }
    private AIScriptTask.Decision act(AIControlService.PlannedAction action) {
        pending = action.type();
        settled = false;
        return new AIScriptTask.Decision(action, false, false, progress());
    }
    private AIScriptTask.Decision end(boolean success, String reason) {
        return terminal = new AIScriptTask.Decision(null, true, success, reason + " " + progress());
    }
    private String progress() {
        return (config.sow() ? "已播种 " : "已收获 " + harvested + "，已补种 ") + planted + "/" + config.limit() + " 株。";
    }
    JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("kind", config.kind()); json.addProperty("radius", config.radius());
        json.addProperty("limit", config.limit()); json.addProperty("seconds", config.seconds());
        json.addProperty("quantity", planted); json.addProperty("harvested", harvested); json.addProperty("replanted", planted);
        json.addProperty("phase", phase.name().toLowerCase(java.util.Locale.ROOT));
        json.addProperty("phaseLabel", switch (phase) {
            case HARVEST -> "寻找成熟作物";
            case VERIFY_HARVEST -> "确认收获";
            case PLANT -> config.sow() ? "寻找空耕地播种" : "原位补种";
            case VERIFY_PLANT -> "确认幼苗";
        });
        if (target != null) json.addProperty("target", target.x() + ", " + target.y() + ", " + target.z());
        return json;
    }
}
