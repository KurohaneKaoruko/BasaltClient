package mc.basalt.client.system.modules.movement;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.session.SessionIsolation;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.utils.InstantItemUse;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.phys.Vec3;

/** Two ways to steer a real elytra glide, without flying abilities or item use. */
public final class ElytraFly extends Module {
    private final ModeSetting mode = new ModeSetting("模式", "平飞悬停", "平飞悬停", "无烟花滑翔");
    private final DoubleSetting speed = new DoubleSetting("飞行速度(格/tick)", 1.0, 0.1, 3.0, 0.1);
    private final DoubleSetting verticalSpeed = new DoubleSetting("垂直速度(格/tick)", 0.5, 0.1, 1.5, 0.1,
            () -> mode.get().equals("平飞悬停"), null);
    private final DoubleSetting acceleration = new DoubleSetting("推进加速度", 0.12, 0.02, 0.5, 0.01,
            () -> mode.get().equals("无烟花滑翔"), null);
    private final BooleanSetting autoDeploy = new BooleanSetting("离地后自动展开", true);
    private Object owner;
    private Object world;
    private int deployCooldown;

    public ElytraFly() {
        super("ElytraFly", "鞘翅飞行", "穿着可用鞘翅离地后，支持 WASD 平飞悬停或沿视线持续无烟花滑翔；滑翔模式按 S 刹车。", Category.Movement);
        addSetting(mode);
        addSetting(speed);
        addSetting(verticalSpeed);
        addSetting(acceleration);
        addSetting(autoDeploy);
    }

    @Override
    public void onEnable() {
        reset();
    }

    @Override
    public void onDisable() {
        reset();
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (owner != mc.player || world != mc.level) {
            reset();
            owner = mc.player;
            world = mc.level;
        }
        if (deployCooldown > 0) deployCooldown--;
        if (!autoDeploy.get() || deployCooldown > 0 || !canPilot() || mc.player.isFallFlying()
                || mc.player.getDeltaMovement().y >= 0) return;
        deployCooldown = 10;
        if (mc.player.tryToStartFallFlying()) {
            mc.getConnection().send(new ServerboundPlayerCommandPacket(mc.player,
                    ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
        }
    }

    private boolean canPilot() {
        return mc != null && mc.isSameThread() && mc.player != null && mc.level != null
                && mc.getConnection() != null && mc.gameMode != null && mc.screen == null
                && !SessionIsolation.isBackgroundContext() && mc.player.isAlive() && !mc.player.isSpectator()
                && !mc.player.onGround() && !mc.player.isPassenger() && !mc.player.isInWater()
                && !mc.player.isInLava() && !mc.player.onClimbable() && !mc.player.getAbilities().flying
                && !mc.player.hasEffect(MobEffects.LEVITATION) && !AIControl.isMouseDetached()
                && mc.player.containerMenu == mc.player.inventoryMenu
                && mc.player.inventoryMenu.getCarried().isEmpty()
                && ElytraFlightPolicy.usableWings(mc.player.getItemBySlot(EquipmentSlot.CHEST))
                && !InstantItemUse.moduleEnabled("Flight") && !InstantItemUse.moduleEnabled("Freecam")
                && !InstantItemUse.moduleEnabled("Blink");
    }

    private static ElytraFly controller(LivingEntity entity) {
        if (entity == null || !Modules.initialized()) return null;
        var module = Modules.get().getByName("ElytraFly");
        return module instanceof ElytraFly flight && flight.isEnabled() && entity == flight.mc.player
                && entity.isFallFlying() && flight.canPilot() ? flight : null;
    }

    public static boolean isControlling(LivingEntity entity) {
        return controller(entity) != null;
    }

    /** Captured at travel HEAD so vanilla gravity does not bias the next steering calculation. */
    public static Vec3 plannedMovement(LivingEntity entity) {
        ElytraFly flight = controller(entity);
        if (flight == null) return null;
        var keys = flight.mc.options;
        if (flight.mode.get().equals("无烟花滑翔")) {
            return ElytraFlightPolicy.glide(entity.getDeltaMovement(), entity.getYRot(), entity.getXRot(),
                    flight.speed.get(), flight.acceleration.get(), keys.keyDown.isDown());
        }
        int forward = (keys.keyUp.isDown() ? 1 : 0) - (keys.keyDown.isDown() ? 1 : 0);
        int right = (keys.keyRight.isDown() ? 1 : 0) - (keys.keyLeft.isDown() ? 1 : 0);
        int vertical = (keys.keyJump.isDown() ? 1 : 0) - (keys.keyShift.isDown() ? 1 : 0);
        return ElytraFlightPolicy.level(forward, right, vertical, entity.getYRot(),
                flight.speed.get(), flight.verticalSpeed.get());
    }

    private void reset() {
        owner = null;
        world = null;
        deployCooldown = 0;
    }
}
