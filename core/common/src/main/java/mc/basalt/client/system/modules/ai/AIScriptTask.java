package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;
import net.minecraft.world.phys.Vec3;

/** Bounded deterministic work. Neither this state machine nor its observations use a model. */
public final class AIScriptTask {
    public record Config(String kind, int radius, int limit, int seconds, AIMiningSettings settings) {
        public Config(String kind, int radius, int limit, int seconds) { this(kind, radius, limit, seconds, null); }
        public Config {
            AIScriptCatalog.Definition definition = AIScriptCatalog.require(kind);
            boolean expedition = definition.requiresMiningSettings();
            if (expedition && settings == null || !expedition && settings != null) throw new IllegalArgumentException("自动搜矿需要明确选择矿物并设置基地。");
            definition.validate(radius, limit, seconds);
        }
        public boolean expedition() { return settings != null; }
        public boolean survey() { return kind.equals("survey_area"); }
        public boolean defend() { return kind.equals("defend_area"); }
        public boolean sow() { return kind.equals("plant_crops"); }
        public boolean farm() { return kind.equals("farm_crops") || sow(); }
        public boolean station() { return AIScriptCatalog.isStation(kind); }
        public boolean watch() { return kind.equals("watch_drops"); }
        public boolean chopping() { return kind.equals("chop_trees"); }
        boolean harvestsBlocks() { return mining() || chopping(); }
        boolean allowsSpecial(String type) {
            return switch (type) {
                case "script_chop" -> chopping();
                case "script_station" -> station();
                case "script_harvest" -> farm() && !sow();
                case "script_replant" -> farm();
                case "script_walk", "script_dig", "script_open", "script_deposit", "script_close" -> expedition();
                default -> false;
            };
        }
        boolean mining() { return kind.equals("mine_ores") || expedition(); }
        String goal() { return AIScriptCatalog.require(kind).name().zh() + " · " + radius + " 格 · 目标 " + limit + " · " + seconds + " 秒"; }
    }

    public record Target(int x, int y, int z, int entityId, String identity) {
        boolean enemy() { return entityId != 0 && identity != null && identity.startsWith("enemy:"); }
        boolean farm() { return entityId == 0 && identity != null && identity.startsWith("farm:"); }
        boolean item() { return entityId != 0 && !enemy(); }
        Vec3 center() { return new Vec3(x + 0.5, y + 0.5, z + 0.5); }
    }
    public record Request(Config config, Vec3 origin, Target target, Vec3 drops, AIMiningTask.View mining, AISurveyTask.View survey, AIFarmTask.Phase farmPhase) {
        public Request(Config config, Vec3 origin, Target target, Vec3 drops, AIMiningTask.View mining, AISurveyTask.View survey) {
            this(config, origin, target, drops, mining, survey, null);
        }
        public Request(Config config, Vec3 origin, Target target, Vec3 drops) { this(config, origin, target, drops, null, null); }
        public Request(Config config, Vec3 origin, Target target, Vec3 drops, AIMiningTask.View mining) { this(config, origin, target, drops, mining, null); }
    }
    public enum State { READY, EMPTY, AIR, MISSING, BLOCKED, DEAD, SEEDLING, HOME }
    public record Sample(State state, Target target, AIControlService.PlannedAction action, int items, String message, AIMiningTask.Report mining, AISurveyTask.Report survey) {
        public Sample(State state, Target target, AIControlService.PlannedAction action, int items, String message) { this(state, target, action, items, message, null, null); }
        public Sample(State state, Target target, AIControlService.PlannedAction action, int items, String message, AIMiningTask.Report mining) { this(state, target, action, items, message, mining, null); }
        static Sample blocked(String message) { return new Sample(State.BLOCKED, null, null, 0, message); }
    }
    record Decision(AIControlService.PlannedAction action, boolean terminal, boolean successful, String message) { }

    final Config config;
    final AIStationScript.Run station;
    private final AIMiningTask expedition;
    private final AISurveyTask survey;
    private final AIDefendTask defender;
    private final AIFarmTask farm;
    private final AIWatchTask watch;
    private Target target;
    private Vec3 drops;
    private String finishedAction = "";
    private int harvested, collected, previousItems = -1, attempts;
    private boolean breaking;
    private boolean interrupted;
    private boolean verifyingMine;

    AIScriptTask(Config config) {
        this.config = config;
        station = AIScriptCatalog.station(config);
        expedition = config.expedition() ? new AIMiningTask(config) : null;
        survey = config.survey() ? new AISurveyTask(config) : null;
        defender = config.defend() ? new AIDefendTask(config) : null;
        farm = config.farm() ? new AIFarmTask(config) : null;
        watch = config.watch() ? new AIWatchTask(config) : null;
    }

    Request request(Vec3 origin) {
        if (expedition != null) return expedition.request();
        if (survey != null) return survey.request(origin);
        if (defender != null) return defender.request(origin);
        if (farm != null) return farm.request(origin);
        if (watch != null) return watch.request(origin);
        return new Request(config, origin, target, drops);
    }
    void actionFinished(String type) {
        if (expedition != null) expedition.finished(type);
        else if (survey != null) survey.finished(type);
        else if (defender != null) defender.finished(type);
        else if (farm != null) farm.finished(type);
        else if (watch != null) watch.finished(type);
        else finishedAction = type;
    }
    void interrupted() {
        if (expedition != null) expedition.interrupted();
        else if (survey != null) survey.interrupted();
        else if (defender != null) defender.interrupted();
        else if (farm != null) farm.interrupted();
        else if (watch != null) watch.interrupted();
        else { interrupted = true; previousItems = -1; }
    }
    void returnHome(String reason) { if (expedition != null) expedition.returnHome(reason); }
    boolean returning() { return expedition != null && expedition.returning() || survey != null && survey.returning() || watch != null && watch.returning(); }

    Decision next(Sample sample) {
        if (expedition != null) return expedition.next(sample);
        if (survey != null) return survey.next(sample);
        if (defender != null) return defender.next(sample);
        if (farm != null) return farm.next(sample);
        if (watch != null) return watch.next(sample);
        if (sample.state == State.BLOCKED) return end(false, sample.message);
        if (previousItems >= 0) collected += Math.max(0, sample.items - previousItems);
        previousItems = sample.items;
        if (breaking && (finishedAction.equals(config.chopping() ? "script_chop" : "mine")
                || interrupted && sample.state == State.AIR)) {
            finishedAction = ""; interrupted = false; breaking = false; verifyingMine = true;
            return act(action("wait", 10, 0, 0, 0, 0, 0, 0, 0));
        }
        // A paused/interrupted mine may have broken its target on the same server tick.
        if (target != null && !target.item() && sample.state == State.AIR
                && verifyingMine && target.equals(sample.target)) {
            harvested++; drops = target.center(); target = null; attempts = 0;
            finishedAction = ""; interrupted = false; verifyingMine = false;
            return act(action("wait", 5, 0, 0, 0, 0, 0, 0, 0));
        }
        interrupted = false;
        if (verifyingMine) return end(false, "挖掘结果未确认；不会重复破坏或跳过校验。");
        if (finishedAction.equals("collect")) {
            finishedAction = "wait_pickup";
            return act(action("wait", 5, 0, 0, 0, 0, 0, 0, 0));
        }
        if (finishedAction.equals("wait_pickup") || finishedAction.equals("wait") && target != null && target.item()) {
            if (sample.state == State.READY) return end(false, "尚未确认拾取成功；可能没有拾取权限或背包容量不足。");
        }
        finishedAction = "";
        if (sample.state == State.AIR || sample.state == State.MISSING) {
            target = null; attempts = 0;
            return act(action("wait", 1, 0, 0, 0, 0, 0, 0, 0));
        }
        if (!config.harvestsBlocks() && collected >= config.limit) return end(true, "已达到拾取数量目标。");
        if (sample.state == State.EMPTY) {
            target = null; attempts = 0;
            if (drops != null) {
                drops = null;
                if (harvested >= config.limit) return end(true, config.chopping() ? "已达到砍伐上限，并已检查附近掉落物。" : "已达到矿石数量目标，并已检查附近掉落物。");
                return act(action("wait", 1, 0, 0, 0, 0, 0, 0, 0));
            }
            if (config.chopping()) return end(true, "范围内没有更多可见、有天然树叶且能安全砍伐的树干。");
            return end(true, config.mining() ? "范围内没有更多可见且可安全到达的矿石。" : "范围内没有更多可安全拾取的掉落物。");
        }
        if (config.harvestsBlocks() && harvested >= config.limit && drops == null) return end(true, config.chopping() ? "已达到砍伐上限。" : "已达到矿石数量目标。");
        if (sample.target == null || sample.action == null) return end(false, "固定任务观察无效；安全停止。");
        if (!sample.target.equals(target)) { target = sample.target; attempts = 0; }
        if (++attempts > 12) return end(false, "同一目标多次没有完成；已停止，避免反复寻路或操作。");
        breaking = !target.item() && sample.action.type().equals(config.chopping() ? "script_chop" : "mine");
        return act(sample.action);
    }

    private Decision act(AIControlService.PlannedAction action) { return new Decision(action, false, false, progress()); }
    private Decision end(boolean success, String reason) { return new Decision(null, true, success, reason + " " + progress()); }
    private String progress() {
        String blocks = config.chopping() ? "已砍伐原木 " + harvested + "/" + config.limit + " 块，"
                : config.mining() ? "已确认矿石 " + harvested + " 块，" : "";
        return blocks + "背包新增 " + collected + " 件。";
    }

    JsonObject toJson() {
        if (station != null) return station.toJson();
        if (expedition != null) return expedition.toJson();
        if (survey != null) return survey.toJson();
        if (defender != null) return defender.toJson();
        if (farm != null) return farm.toJson();
        if (watch != null) return watch.toJson();
        JsonObject result = new JsonObject();
        result.addProperty("kind", config.kind); result.addProperty("radius", config.radius);
        result.addProperty("limit", config.limit); result.addProperty("seconds", config.seconds);
        result.addProperty(config.chopping() ? "chopped" : "mined", harvested); result.addProperty("collected", collected);
        result.addProperty("quantity", config.harvestsBlocks() ? harvested : collected);
        if (target != null) result.addProperty("target", target.item() ? "item #" + target.entityId : target.x + ", " + target.y + ", " + target.z);
        return result;
    }

    static AIControlService.PlannedAction action(String type, int ticks, double yaw, double pitch,
                                                int x, int y, int z, int entity, int slot) {
        return new AIControlService.PlannedAction(type, 0, 0, ticks, yaw, pitch, x, y, z, entity, slot, 0, "", "");
    }

    static AIControlService.PlannedAction action(String type, int ticks, double yaw, double pitch,
                                                int x, int y, int z, int entity, int slot, String itemId) {
        return new AIControlService.PlannedAction(type, 0, 0, ticks, yaw, pitch, x, y, z, entity, slot, 0,
                itemId == null ? "" : itemId, "");
    }
}
