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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.effect.MobEffects;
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
        super("ElytraFly", "鞘翅飞行", "穿好鞘翅，按跳跃键起飞。平飞用 WASD 移动、跳跃升高、潜行下降，松键悬停。无烟花滑翔沿视线推进，按 S 刹车。", Category.Movement);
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
        if (mc.player == null || mc.player.onGround()) {
            deployCooldown = 0;
            return;
        }
        if (deployCooldown > 0) deployCooldown--;
        if (!autoDeploy.get() || deployCooldown > 0 || mc.player.isFallFlying() || !canPilot()) return;
        // At tick start, input still describes the jump that just took us off the ground.
        if (!mc.player.input.jumping && mc.player.getDeltaMovement().y >= 0) return;
        // Some accessory integrations use their own client start hook and network request.
        if (ElytraEquipment.deploy(mc.player)) deployCooldown = 10;
    }

    private boolean canPilot() {
        return mc != null && mc.isSameThread() && mc.player != null && mc.level != null
                && mc.getConnection() != null && mc.gameMode != null
                && ElytraFlightPolicy.screenAllowed(mc.screen == null,
                        mc.screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>, mc.isPaused())
                && !SessionIsolation.isBackgroundContext() && mc.player.isAlive() && !mc.player.isSpectator()
                && !mc.player.onGround() && !mc.player.isPassenger() && !mc.player.isInWater()
                && !mc.player.isInLava() && !mc.player.onClimbable() && !mc.player.getAbilities().flying && !mc.player.noPhysics
                && !mc.player.hasEffect(MobEffects.LEVITATION) && !AIControl.isMouseDetached()
                && !InstantItemUse.moduleEnabled("Freecam") && !InstantItemUse.moduleEnabled("Blink");
    }

    private static ElytraFly controller(LivingEntity entity) {
        if (!(entity instanceof net.minecraft.client.player.LocalPlayer) || !Modules.initialized()) return null;
        var module = Modules.get().getByName("ElytraFly");
        return module instanceof ElytraFly flight && flight.isEnabled() && entity == flight.mc.player
                // The real glide flag already passed vanilla/loader checks, including accessory wings.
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
        // Inventory typing/clicking is not movement input. Level mode holds position; glide keeps momentum.
        if (flight.mc.screen != null) return flight.mode.get().equals("无烟花滑翔") ? entity.getDeltaMovement() : Vec3.ZERO;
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
