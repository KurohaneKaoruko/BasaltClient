package mc.basalt.addons.tfc.forge;

import java.util.List;

/** At most one unacknowledged button request. An unchanged state is never blindly retried. */
public final class ForgeController {
    private ForgeSnapshot observed, pending;
    private ForgeAction pendingAction;
    private List<ForgeAction> plan = List.of();
    private int index;
    private long sentAt, nextAt;
    private boolean stalled;
    private String status = "等待砧就绪";

    public ForgeAction next(ForgeSnapshot current, long tick, int delay) {
        if (observed == null || !observed.context().equals(current.context())) reset();
        if (stalled) return null;
        if (pending != null) {
            if (sameProgress(pending, current)) {
                if (tick - sentAt >= 100) { stalled = true; status = "同步超时，请关闭并重新打开砧"; }
                return null;
            }
            if (!current.acknowledged(pending, pendingAction)) plan = List.of();
            pending = null; pendingAction = null;
        } else if (observed != null && !sameProgress(observed, current)) plan = List.of();
        observed = current;
        if (current.complete(current.work(), current.history())) { status = "加工完成，等待物品更新"; return null; }
        if (tick < nextAt) return null;
        if (plan.isEmpty() || index >= plan.size()) {
            var result = ForgePlanner.solve(current);
            if (result.isEmpty()) { stalled = true; status = "当前配方没有安全的打铁路径"; return null; }
            plan = result.get(); index = 0;
        }
        ForgeAction action = plan.get(index++);
        pending = current; pendingAction = action; sentAt = tick; nextAt = tick + Math.max(1, delay);
        status = "最少步骤 " + index + "/" + plan.size() + " · 等待服务端确认";
        return action;
    }

    private static boolean sameProgress(ForgeSnapshot a, ForgeSnapshot b) {
        return a.context().equals(b.context()) && a.work() == b.work() && a.history() == b.history()
                && a.total() == b.total() && a.target() == b.target() && a.tolerance() == b.tolerance() && a.rules().equals(b.rules());
    }

    public String status() { return status; }
    public void reset() {
        observed = pending = null; pendingAction = null; plan = List.of(); index = 0;
        sentAt = nextAt = 0; stalled = false; status = "等待砧就绪";
    }
}
