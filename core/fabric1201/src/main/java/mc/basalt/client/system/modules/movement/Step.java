package mc.basalt.client.system.modules.movement;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.mixin.session.EntityStepHeightAccess;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.ModeSetting;

public class Step extends Module {
    private final ModeSetting mode = new ModeSetting("模式", "Vanilla", "Vanilla", "Packet");
    private final DoubleSetting height = new DoubleSetting("高度", 1.0, 0.5, 2.5, 0.5);
    private final BooleanSetting entities = new BooleanSetting("对实体生效", false);
    private final BooleanSetting inLiquids = new BooleanSetting("液体中生效", false);
    private float originalHeight;
    private boolean capturedOriginal;

    public Step() {
        super("Step", "自动上台阶", "无需跳跃走上高处，支持多种模式。", Category.Movement);
        addSetting(mode);
        addSetting(height);
        addSetting(entities);
        addSetting(inLiquids);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        capturedOriginal = false;
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (mc.player == null || !inLiquids.get() && (mc.player.isInWater() || mc.player.isInLava())) return;
        if (mode.get().equals("Vanilla")) {
            EntityStepHeightAccess access = (EntityStepHeightAccess) mc.player;
            if (!capturedOriginal) {
                originalHeight = access.basalt$stepHeight();
                capturedOriginal = true;
            }
            access.basalt$stepHeight(height.get().floatValue());
        } else if (mode.get().equals("Packet") && mc.player.onGround() && mc.player.horizontalCollision) {
            mc.player.setOnGround(false);
            mc.player.setDeltaMovement(mc.player.getDeltaMovement().x, height.get() * 0.42,
                    mc.player.getDeltaMovement().z);
        }
    }

    @Override
    public void onDisable() {
        super.onDisable();
        if (mc.player != null && capturedOriginal) {
            ((EntityStepHeightAccess) mc.player).basalt$stepHeight(originalHeight);
        }
    }
}
