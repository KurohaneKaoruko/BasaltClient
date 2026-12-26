package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Pure expedition state. Its snapshots, not live worlds, cross the owning actor thread boundary. */
public final class AIMiningTask {
    public enum Phase { PREPARING, SEARCHING, COLLECTING, RETURNING, STORING, RESUMING, VERIFYING }
    public record View(Phase phase, AIScriptTask.Target target, AIScriptTask.Target verify, Vec3 drops,
                       List<BlockPos> explored, Set<BlockPos> rejectedChests, List<BlockPos> trail,
                       int trailIndex, boolean finishing) {
        public View { explored = List.copyOf(explored); rejectedChests = Set.copyOf(rejectedChests); trail = List.copyOf(trail); }
    }
    public record Report(String event, Vec3 position, int cargo, boolean full) { }

    private final AIScriptTask.Config config;
    private Phase phase = Phase.PREPARING, afterVerify;
    private AIScriptTask.Target target, verify;
    private Vec3 drops;
    private Vec3 deferredDrops;
    private final List<BlockPos> trail = new ArrayList<>(), explored = new ArrayList<>();
    private final Set<BlockPos> rejectedChests = new LinkedHashSet<>();
    private int trailIndex, mined, deposited, trips, previousCargo = -1, attempts, verifyTicks;
    private boolean finishing, verifyOre, completedAction;
    private AIControlService.PlannedAction action;
    private String reason = "", lastPosition = "";

    AIMiningTask(AIScriptTask.Config config) { this.config = config; }
    AIScriptTask.Request request() {
        return new AIScriptTask.Request(config, config.settings().base(), target, drops,
                new View(phase, target, verify, drops, explored, rejectedChests, trail, trailIndex, finishing));
    }
    boolean returning() { return finishing || phase == Phase.RETURNING || phase == Phase.STORING; }
    void returnHome(String reason) { if (!finishing) { finishing = true; this.reason = reason; beginReturn(); } }
    void interrupted() { completedAction = false; }
    void finished(String type) {
        completedAction = true;
        if (action != null && (type.equals("mine") || type.equals("script_dig"))) {
            verify = new AIScriptTask.Target(action.targetX(), action.targetY(), action.targetZ(), 0, action.itemId());
            verifyOre = type.equals("mine"); afterVerify = phase; phase = Phase.VERIFYING; verifyTicks = 0;
        }
    }

    AIScriptTask.Decision next(AIScriptTask.Sample sample) {
        if (sample.state() == AIScriptTask.State.BLOCKED) return end(false, sample.message());
        Report report = sample.mining();
        if (report == null || report.position() == null) return end(false, "搜矿观察无效；已停止。");
        String position = BlockPos.containing(report.position()).toShortString();
        if (completedAction && action != null && action.type().equals("script_deposit") && previousCargo > report.cargo()) deposited += previousCargo - report.cargo();
        previousCargo = report.cargo(); completedAction = false;
        if (!position.equals(lastPosition)) { attempts = 0; lastPosition = position; }
        remember(report.position());
        if (phase == Phase.VERIFYING) {
            if (verifyTicks == 0) { verifyTicks++; return waitStep(10); }
            if (report.event().equals("broken")) {
                phase = afterVerify; verify = null;
                if (verifyOre) { mined++; drops = target == null ? report.position() : target.center(); target = null; phase = Phase.COLLECTING; }
                return waitStep(verifyOre ? 15 : 2);
            }
            if (++verifyTicks > 8) return end(false, "服务端未确认方块被挖掉；不会重复发送破坏。");
            return waitStep(5);
        }
        if (!returning() && report.full()) {
            if (report.full() && report.cargo() == 0) return end(false, "背包全是保留物资，无法腾出采矿空间。");
            beginReturn(); return waitStep(1);
        }
        switch (report.event()) {
            case "at_base" -> {
                target = null; rejectedChests.clear();
                if (phase == Phase.PREPARING) {
                    trail.clear(); trail.add(config.settings().baseBlock());
                    phase = report.cargo() > 0 ? Phase.STORING : Phase.SEARCHING;
                } else { phase = Phase.STORING; trips++; }
                return waitStep(1);
            }
            case "return_step" -> { trailIndex--; return waitStep(1); }
            case "resume_step" -> { trailIndex++; return waitStep(1); }
            case "resumed" -> {
                phase = deferredDrops == null ? Phase.SEARCHING : Phase.COLLECTING;
                drops = deferredDrops; deferredDrops = null; target = null; return waitStep(1);
            }
            case "explored" -> {
                if (target != null) explored.add(new BlockPos(target.x(), target.y(), target.z()));
                target = null; attempts = 0;
                if (explored.size() > 4096) returnHome("探索记录达到上限，已返航。");
                return waitStep(1);
            }
            case "exploration_exhausted" -> { returnHome("工作范围内可安全探索的路线已用尽，已返航。"); return waitStep(1); }
            case "drops_done" -> {
                drops = null; target = null;
                if (mined >= config.limit()) returnHome("已达到目标矿石数量，已返航存放。");
                else phase = Phase.SEARCHING;
                return waitStep(1);
            }
            case "chest_full" -> {
                var chest = sample.target() == null ? target : sample.target();
                if (chest != null) rejectedChests.add(new BlockPos(chest.x(), chest.y(), chest.z()));
                target = null; attempts = 0;
            }
            case "stored" -> {
                target = null;
                if (finishing) return end(true, reason.isEmpty() ? "已返航并存放采集物。" : reason);
                phase = Phase.RESUMING; trailIndex = 1; return waitStep(1);
            }
            default -> { }
        }
        if (sample.action() == null) return end(false, sample.message().isEmpty() ? "没有可执行的安全搜矿动作。" : sample.message());
        if (sample.target() != null && !sample.target().equals(target)) { target = sample.target(); attempts = 0; }
        if (++attempts > 160) return end(false, "目标长时间没有进展；已停止并保留背包。");
        action = sample.action();
        return new AIScriptTask.Decision(action, false, false, progress());
    }

    private void beginReturn() {
        if (drops != null) deferredDrops = drops;
        phase = Phase.RETURNING; target = null; drops = null; trailIndex = trail.size() - 1; attempts = 0;
    }
    private void remember(Vec3 at) {
        if (phase != Phase.SEARCHING && phase != Phase.COLLECTING && phase != Phase.VERIFYING) return;
        BlockPos pos = BlockPos.containing(at);
        if (trail.isEmpty() || !trail.get(trail.size() - 1).equals(pos)) {
            int earlier = trail.lastIndexOf(pos);
            if (earlier >= 0) trail.subList(earlier + 1, trail.size()).clear();
            else if (trail.size() < 8192) trail.add(pos);
            else returnHome("回程记录达到上限，已返航。");
        }
    }
    private AIScriptTask.Decision waitStep(int ticks) {
        action = AIScriptTask.action("wait", ticks, 0, 0, 0, 0, 0, 0, 0);
        return new AIScriptTask.Decision(action, false, false, progress());
    }
    private AIScriptTask.Decision end(boolean success, String message) { return new AIScriptTask.Decision(null, true, success, message + " " + progress()); }
    private String progress() { return label(phase) + " · 矿石 " + mined + "/" + config.limit() + " · 已存 " + deposited + " 件 · 返航 " + trips + " 次"; }
    private static String label(Phase phase) {
        return switch (phase) { case PREPARING -> "前往基地"; case SEARCHING -> "搜索与挖路"; case COLLECTING -> "收集矿物";
            case RETURNING -> "满载返航"; case STORING -> "基地存放"; case RESUMING -> "返回采矿点"; case VERIFYING -> "确认挖掘结果"; };
    }
    JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("kind", config.kind()); json.addProperty("radius", config.radius()); json.addProperty("limit", config.limit());
        json.addProperty("seconds", config.seconds()); json.addProperty("mined", mined); json.addProperty("quantity", mined);
        json.addProperty("deposited", deposited); json.addProperty("trips", trips); json.addProperty("phase", phase.name().toLowerCase(java.util.Locale.ROOT));
        json.addProperty("phaseLabel", label(phase)); json.add("mining", config.settings().toJson());
        if (target != null) json.addProperty("target", target.x() + ", " + target.y() + ", " + target.z());
        return json;
    }
}
