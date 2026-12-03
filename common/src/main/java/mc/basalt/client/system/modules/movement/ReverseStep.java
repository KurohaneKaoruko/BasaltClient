package mc.basalt.client.system.modules.movement;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.system.settings.DoubleSetting;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.OptionalDouble;

/** Adds a single controlled downward impulse while descending toward a safe nearby floor. */
public class ReverseStep extends Module {
    private final DoubleSetting triggerDistance = new DoubleSetting("触发距离 / Trigger distance", 1.5, 0.5, 3.0, 0.1);
    private final DoubleSetting maxAddedDownwardSpeed = new DoubleSetting(
            "最大附加下落速度 / Max added fall speed", 0.2, 0.05, 0.8, 0.05);

    private Object trackedPlayer;
    private Object trackedLevel;
    private boolean acceleratedThisFall;

    public ReverseStep() {
        super("ReverseStep", "反向落步 / Reverse Step",
                "接近安全落地点时加快下落，不影响水平移动。 / Accelerates descent toward a nearby safe landing without changing horizontal movement.",
                Category.Movement);
        addSetting(triggerDistance);
        addSetting(maxAddedDownwardSpeed);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        resetFallTracking();
    }

    @Override
    public void onDisable() {
        resetFallTracking();
        super.onDisable();
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) {
            resetFallTracking();
            return;
        }
        if (trackedPlayer != mc.player || trackedLevel != mc.level) {
            trackedPlayer = mc.player;
            trackedLevel = mc.level;
            acceleratedThisFall = false;
        }
        if (mc.player.onGround()) {
            acceleratedThisFall = false;
            return;
        }
        if (acceleratedThisFall) {
            return;
        }

        Vec3 velocity = mc.player.getDeltaMovement();
        if (!Double.isFinite(velocity.x) || !Double.isFinite(velocity.y) || !Double.isFinite(velocity.z)) {
            return;
        }

        double landingDistance = findSafeLandingDistance(triggerDistance.get());
        ReverseStepPolicy.Environment environment = new ReverseStepPolicy.Environment(
                mc.player != null,
                mc.level != null,
                mc.screen != null,
                mc.player.isAlive(),
                mc.player.isSpectator(),
                flightModuleEnabled(),
                mc.player.getAbilities().flying,
                mc.player.isFallFlying(),
                mc.player.noPhysics,
                mc.player.isPassenger() || mc.player.getVehicle() != null,
                mc.player.isInWater(),
                mc.player.isInLava(),
                mc.player.onClimbable(),
                mc.player.isSwimming(),
                AIControl.isMovementActive());
        ReverseStepPolicy.Conditions conditions = new ReverseStepPolicy.Conditions(
                isEnabled(), environment, mc.player.onGround(),
                Double.isFinite(landingDistance), landingDistance, triggerDistance.get(), velocity.y);
        if (!ReverseStepPolicy.shouldAccelerate(conditions)) {
            return;
        }

        OptionalDouble acceleratedY = ReverseStepPolicy.acceleratedVelocityY(
                velocity.y, maxAddedDownwardSpeed.get());
        if (acceleratedY.isEmpty()) {
            return;
        }
        mc.player.setDeltaMovement(velocity.x, acceleratedY.getAsDouble(), velocity.z);
        acceleratedThisFall = true;
    }

    private boolean flightModuleEnabled() {
        Module flight = Modules.get().getByName("Flight");
        return flight != null && flight.isEnabled();
    }

    /** Returns NaN unless the vertical collider ray finds a safe solid landing surface in range. */
    private double findSafeLandingDistance(double maxDistance) {
        if (!Double.isFinite(maxDistance) || maxDistance <= 0.0) {
            return Double.NaN;
        }

        var bounds = mc.player.getBoundingBox();
        double x = (bounds.minX + bounds.maxX) * 0.5;
        double z = (bounds.minZ + bounds.maxZ) * 0.5;
        double feetY = bounds.minY;
        if (!Double.isFinite(x) || !Double.isFinite(z) || !Double.isFinite(feetY)) {
            return Double.NaN;
        }

        Vec3 start = new Vec3(x, feetY + 0.001, z);
        Vec3 end = new Vec3(x, feetY - maxDistance, z);
        BlockHitResult hit = mc.level.clip(new ClipContext(start, end,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK) {
            return Double.NaN;
        }

        BlockPos position = hit.getBlockPos();
        if (!mc.level.hasChunkAt(position) || !isSafeLandingBlock(mc.level.getBlockState(position))) {
            return Double.NaN;
        }

        double distance = feetY - hit.getLocation().y;
        return Double.isFinite(distance) && distance >= 0.0 && distance <= maxDistance
                ? distance : Double.NaN;
    }

    private static boolean isSafeLandingBlock(BlockState state) {
        return state.blocksMotion()
                && state.getFluidState().isEmpty()
                && !state.is(Blocks.CACTUS)
                && !state.is(Blocks.MAGMA_BLOCK)
                && !state.is(Blocks.CAMPFIRE)
                && !state.is(Blocks.SOUL_CAMPFIRE)
                && !state.is(Blocks.SWEET_BERRY_BUSH)
                && !state.is(Blocks.WITHER_ROSE)
                && !state.is(Blocks.POINTED_DRIPSTONE);
    }

    private void resetFallTracking() {
        trackedPlayer = null;
        trackedLevel = null;
        acceleratedThisFall = false;
    }
}
