package mc.basalt.client.system.modules.render;

import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/** Removes first-person fluid fog and view overlays while inside fluids/non-solid blocks. */
public final class FluidVision extends Module {
    public FluidVision() {
        super("FluidVision", "液体清晰", "在水、熔岩和其他非实体方块中清除雾效与视野遮罩。",
                Category.Render);
    }

    public static boolean shouldClear(Camera camera) {
        if (camera == null || !Modules.initialized()) {
            return false;
        }
        Module module = Modules.get().getByName("FluidVision");
        if (!(module instanceof FluidVision fluidVision) || !fluidVision.isEnabled()) {
            return false;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return false;
        }

        BlockPos position = BlockPos.containing(camera.getPosition());
        BlockState state = minecraft.level.getBlockState(position);
        FluidState fluidState = minecraft.level.getFluidState(position);
        boolean cameraInFluid = camera.getFluidInCamera() != FogType.NONE
                || !fluidState.isEmpty()
                && camera.getPosition().y < position.getY() + fluidState.getHeight(minecraft.level, position);
        boolean cameraInsideNonSolidBlock = !state.isAir()
                && state.getCollisionShape(minecraft.level, position).isEmpty();
        return FluidVisionPolicy.shouldClearView(true, cameraInFluid, cameraInsideNonSolidBlock);
    }
}
