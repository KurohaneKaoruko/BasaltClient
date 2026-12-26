package mc.basalt.addons.tfc;

import mc.basalt.addons.tfc.knapping.KnappingAccess;
import mc.basalt.addons.tfc.knapping.KnappingBatch;
import mc.basalt.addons.tfc.knapping.KnappingBatchSession;
import mc.basalt.addons.tfc.knapping.KnappingController;
import mc.basalt.addons.tfc.knapping.KnappingLayout;
import mc.basalt.addons.tfc.knapping.KnappingOverlay;
import mc.basalt.addons.tfc.knapping.KnappingPattern;
import mc.basalt.addons.tfc.knapping.KnappingPlanner;
import mc.basalt.addons.tfc.knapping.NativeKnappingAccess;
import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.event.events.KeyEvent;
import mc.basalt.client.event.events.MouseEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.ui.theme.Lang;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

public final class KnappingHelper extends Module {
    private final KnappingAccess access;
    private final KnappingController controller = new KnappingController();
    private final KnappingOverlay overlay = new KnappingOverlay(this);
    private final DoubleSetting delay = new DoubleSetting("削制间隔 Tick", 2, 1, 20, 1);
    private KnappingAccess.Target selected;
    private KnappingAccess.View view;
    private Object context;
    private long tick;
    private int craftCount = 1;
    private KnappingBatchSession batch;
    private String startFailure = "";
    private int lastBatchCompleted, lastBatchRequested;
    private String lastBatchStatus = "";

    public KnappingHelper(KnappingAccess access) {
        super("TFCKnappingHelper", "削制助手", "在原生削制界面预览配方并明确启动；单次手动收取，指定次数批量自动收取并逐份制作。", Category.World);
        this.access = access;
        addSetting(delay);
    }

    @Override public void onEnable() { clear(); tick = 0; }
    @Override public void onDisable() { clear(); }
    @Override public String getDescription() { return super.getDescription() + "\n" + status(); }

    private void clear() {
        controller.reset();
        access.invalidate();
        overlay.reset();
        context = null;
        selected = null;
        view = null;
        batch = null;
        craftCount = 1;
        startFailure = "";
        lastBatchCompleted = lastBatchRequested = 0;
        lastBatchStatus = "";
    }

    private KnappingAccess.View refresh() {
        if (!isEnabled()) return null;
        KnappingAccess.View current = access.observe(mc, selected);
        if (current == null) {
            int completed = batchCompleted(), requested = batchRequested();
            String result = batch != null && !batch.running() ? status() : lastBatchStatus;
            clear(); lastBatchCompleted = completed; lastBatchRequested = requested; lastBatchStatus = result;
            return null;
        }
        if (!current.context().equals(context)) {
            if (batch != null && batch.running()) batch.stop(Lang.get("原生界面已变化", "Native menu changed"));
            controller.reset();
            selected = null;
            overlay.reset();
            context = current.context();
            current = access.observe(mc, null);
        }
        if (selected != null && !current.recipeValid()) {
            controller.stop(KnappingController.Stop.RECIPE);
            selected = null;
            access.invalidate();
            current = access.observe(mc, null);
        }
        if (!current.materialValid() && controller.running()) controller.stop(KnappingController.Stop.MATERIAL);
        view = current;
        return view;
    }

    @EventHandler public void tick(TickEvent.Post event) {
        tick++;
        if (batch != null && batch.running() && batch.progress().state() != KnappingBatch.State.CRAFTING) {
            if (batch.advance(tick)) continueBatch();
            return;
        }
        KnappingAccess.View current = refresh();
        if (current == null || selected == null) return;
        if (batch != null && batch.running() && !batch.validCraft()) { controller.stop(KnappingController.Stop.CONTEXT); return; }
        int cell = controller.next(current.context(), selected.recipe(), current.mask(), current.materialValid(),
                current.recipeValid(), current.resultMatches(), tick, delay.get().intValue());
        if (cell >= 0 && !access.clickCell(mc, cell)) controller.stop(KnappingController.Stop.BUTTON);
        if (batch != null && batch.running()) {
            if (controller.state() == KnappingController.State.STOPPED) batch.stop(stopMessage());
            else if (controller.state() == KnappingController.State.COMPLETE) batch.collect(tick);
        }
    }

    private void continueBatch() {
        KnappingAccess.View next = access.observe(mc, batch.target());
        if (next == null || !next.materialValid() || !next.recipeValid() || next.mask() != KnappingPattern.FULL) {
            batch.stop(Lang.get("下一份的材料或配方不再有效", "Next craft material or recipe is no longer valid")); return;
        }
        var matching = next.targets().stream().filter(entry -> entry.id().equals(batch.target().id())
                && entry.recipe() == batch.target().recipe()).findFirst().orElse(null);
        if (matching == null) { batch.stop(Lang.get("下一份的目标配方已变化", "Target recipe changed for the next craft")); return; }
        context = next.context(); view = next; selected = matching; overlay.close(); controller.reset();
        var plan = preview();
        if (!plan.reachable() || !controller.start(context, selected.recipe(), view.mask(), plan.target(), tick))
            batch.stop(Lang.get("下一份无法安全开始", "Next craft could not start safely"));
    }

    public KnappingAccess.View view() { return view; }
    public KnappingAccess.Target selected() { return selected; }
    public KnappingController.State state() { return controller.state(); }
    public boolean running() { return controller.running() || batch != null && batch.running(); }
    public int craftCount() { return craftCount; }
    public void craftCount(int value) { if (!running()) craftCount = Math.max(1, Math.min(64, value)); }
    public int batchCompleted() { return batch == null ? lastBatchCompleted : batch.progress().completed(); }
    public int batchRequested() { return batch == null ? lastBatchRequested : batch.progress().requested(); }
    public KnappingPlanner.Preview preview() {
        return view == null || selected == null ? null : KnappingPlanner.preview(view.mask(), selected.pattern());
    }

    public void select(KnappingAccess.Target target) {
        if (refresh() == null || !view.targets().contains(target)) return;
        controller.reset();
        batch = null;
        startFailure = "";
        lastBatchStatus = ""; lastBatchCompleted = lastBatchRequested = 0;
        selected = target;
        refresh();
    }

    public boolean canStart() {
        KnappingPlanner.Preview plan = preview();
        return view != null && selected != null && view.materialValid() && view.recipeValid() && !running()
                && plan != null && plan.reachable() && !(plan.remaining() == 0 && view.resultMatches());
    }

    public boolean startOnce() {
        if (refresh() == null || !canStart()) return false;
        batch = null;
        startFailure = "";
        KnappingPlanner.Preview plan = preview();
        boolean started = controller.start(context, selected.recipe(), view.mask(), plan.target(), tick);
        if (started) overlay.close();
        return started;
    }

    public boolean startSelected() {
        if (craftCount == 1) return startOnce();
        if (refresh() == null || !canStart() || !(access instanceof NativeKnappingAccess nativeAccess)) return false;
        try {
            KnappingBatchSession next = nativeAccess.batch(mc, selected, craftCount, tick);
            if (!next.canFit()) { startFailure = Lang.get("背包空间不足；批量未启动", "Inventory full; batch was not started"); return false; }
            var plan = preview();
            if (!controller.start(context, selected.recipe(), view.mask(), plan.target(), tick)) return false;
            batch = next; startFailure = ""; overlay.close(); return true;
        } catch (IllegalArgumentException invalid) {
            startFailure = Lang.get("当前原料或手持位置不支持安全批量", "Current material or held-item position does not support safe batching"); return false;
        }
    }

    public String consumption() {
        if (view == null) return "";
        // Both supported TFC versions still shrink completion-consumed materials in creative.
        if (view.creative() && !view.consumeOnComplete()) return Lang.get("创造模式不消耗原料", "Creative mode: no material consumption");
        return Lang.get("原料 " + view.consumption() + " 个，" + (view.consumeOnComplete() ? "取出成品时消耗" : "首次削格时消耗"),
                view.consumption() + " material(s), consumed " + (view.consumeOnComplete() ? "when collecting" : "on the first chip"));
    }

    public String status() {
        if (!startFailure.isEmpty()) return startFailure;
        if (batch == null && view == null && !lastBatchStatus.isEmpty()) return lastBatchStatus;
        if (batch != null) {
            String count = batch.progress().completed() + " / " + batch.progress().requested();
            if (batch.progress().state() == KnappingBatch.State.COMPLETE) return Lang.get("批量完成 " + count + " 次，成品已收取", "Batch complete " + count + "; output collected");
            if (batch.progress().state() == KnappingBatch.State.STOPPED) return Lang.get("批量停止 " + count + " · ", "Batch stopped " + count + " · ") + batch.reason();
            if (batch.progress().state() == KnappingBatch.State.COLLECTING) return Lang.get("已完成 " + count + " · 等待服务端确认收取", "Completed " + count + " · waiting for server collection");
            if (batch.progress().state() == KnappingBatch.State.REOPENING) return Lang.get("已完成 " + count + " · 原生重开下一份", "Completed " + count + " · opening next native craft");
            return Lang.get("批量制作 " + (batch.progress().completed() + 1) + " / " + batch.progress().requested() + " · 已收取 " + batch.progress().completed() + " 次",
                    "Batch " + (batch.progress().completed() + 1) + " / " + batch.progress().requested() + " · " + batch.progress().completed() + " collected");
        }
        if (view == null) return Lang.get("等待打开群峦削制界面", "Open a TFC knapping screen");
        if (!view.materialValid()) return Lang.get("当前原料已变化，请重新打开削制界面", "Material changed; reopen the knapping screen");
        if (controller.state() == KnappingController.State.STOPPED) return stopMessage();
        if (controller.state() == KnappingController.State.COMPLETE && !view.resultMatches())
            return Lang.get("本次制作已结束；请重新打开界面开始下一件", "Craft finished; reopen the screen for another item");
        if (view.resultMatches() && preview() != null && preview().remaining() == 0)
            return Lang.get("目标成品已就绪，请手动取出", "Target ready; collect it manually");
        if (controller.state() == KnappingController.State.WAITING)
            return Lang.get("等待服务端确认目标成品，不会重发", "Waiting for the server result; no retries");
        if (running()) return Lang.get("逐格削制中 · 已发送 " + controller.sent() + " 次", "Chipping · " + controller.sent() + " sent");
        if (selected == null) return Lang.get("点击助手选择配方；选择不会消耗原料", "Choose a target; selection consumes nothing");
        KnappingPlanner.Preview plan = preview();
        if (!plan.reachable()) return Lang.get("所需保留格已被削掉；换配方或重新打开", "Required material was removed; choose another target or reopen");
        return Lang.get("还需削除 " + plan.remaining() + " 格 · 等待手动开始", plan.remaining() + " cells left · start manually");
    }

    private String stopMessage() {
        return switch (controller.reason()) {
            case TIMEOUT -> Lang.get("成品同步超时，已停止；请检查后手动重启", "Result timeout; stopped without retrying");
            case RECIPE -> Lang.get("配方已更新，请重新选择目标", "Recipes changed; select the target again");
            case MATERIAL -> Lang.get("当前原料已变化，已停止", "Material changed; stopped");
            case BUTTON -> Lang.get("原生削制按钮不可用，已停止", "Native knapping button unavailable; stopped");
            case PATTERN -> Lang.get("图案已改变，已停止；需手动重新开始", "Pattern changed; restart explicitly");
            default -> Lang.get("已停止；如需继续，请手动开始一次", "Stopped; start again explicitly to continue");
        };
    }

    private boolean active(Screen screen) {
        return isEnabled() && screen == mc.screen && access.isScreen(screen)
                && (batch != null && batch.running() && batch.progress().state() != KnappingBatch.State.CRAFTING || refresh() != null);
    }

    private void stopManual() {
        controller.stop(KnappingController.Stop.MANUAL);
        if (batch != null) batch.stop(Lang.get("手动操作已停止批量；不会自动恢复", "Manual input stopped the batch; no automatic resume"));
    }

    @EventHandler public void batchKey(KeyEvent event) {
        if (batch != null && batch.running() && event.getAction() > 0) stopManual();
    }

    @EventHandler public void batchMouse(MouseEvent event) {
        if (batch != null && batch.running() && event.getAction() > 0) stopManual();
    }

    public void render(Screen screen, GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (active(screen)) overlay.render(graphics, mouseX, mouseY, partialTick);
    }

    public boolean mouseClicked(Screen screen, double x, double y, int button) {
        if (!active(screen)) return false;
        if (running()) {
            stopManual();
            if (KnappingLayout.helper(view.left(), view.top()).contains(x, y)) return true;
        }
        return overlay.mouseClicked(x, y, button);
    }

    public boolean keyPressed(Screen screen, int key, int scan, int modifiers) {
        if (!active(screen)) return false;
        if (running()) stopManual();
        return overlay.keyPressed(key, scan, modifiers);
    }

    public boolean charTyped(Screen screen, char character, int modifiers) {
        if (!active(screen)) return false;
        if (running()) stopManual();
        return overlay.charTyped(character, modifiers);
    }

    /** Native input hooks call this for drag/scroll; native helper clicks do not traverse those hooks. */
    public boolean otherInput(Screen screen) {
        if (!active(screen)) return false;
        if (running()) stopManual();
        return overlay.open();
    }

    public boolean releaseInput(Screen screen) { return active(screen) && overlay.open(); }
}
