package mc.basalt.addons.tfc;

import mc.basalt.addons.tfc.forge.ForgeAction;
import mc.basalt.addons.tfc.forge.ForgeController;
import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.DoubleSetting;

public final class AutoSmith extends Module {
    private final AnvilAccess access;
    private final ForgeController controller = new ForgeController();
    private final DoubleSetting delay = new DoubleSetting("敲击间隔 Tick", 2, 1, 20, 1);
    private long tick;
    private String status = "等待打开群峦砧界面";

    public AutoSmith(AnvilAccess access) {
        super("TFCAutoSmith", "自动打铁", "仅在群峦砧界面加工已选目标，按满足配方规则的最少步骤敲击；温度不足或缺锤时等待。", Category.World);
        this.access = access;
        addSetting(delay);
    }

    @Override public void onEnable() { controller.reset(); tick = 0; }
    @Override public void onDisable() { controller.reset(); }
    @Override public String getDescription() { return super.getDescription() + "\n" + status; }

    @EventHandler
    public void tick(TickEvent.Post event) {
        tick++;
        AnvilAccess.Observation observation = access.observe(mc);
        if (observation.state() == null) { controller.reset(); status = observation.status(); return; }
        ForgeAction action = controller.next(observation.state(), tick, delay.get().intValue());
        status = controller.status();
        if (action != null) access.send(action);
    }
}
