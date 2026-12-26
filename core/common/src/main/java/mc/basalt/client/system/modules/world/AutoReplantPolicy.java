package mc.basalt.client.system.modules.world;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Crop support and interaction guards shared with regression checks. */
public final class AutoReplantPolicy {
    private AutoReplantPolicy() {
    }

    public record CropPlan(Block crop, Item seed, Block soil) {
    }

    public static CropPlan cropPlan(Block block) {
        if (block == Blocks.WHEAT) return new CropPlan(block, Items.WHEAT_SEEDS, Blocks.FARMLAND);
        if (block == Blocks.CARROTS) return new CropPlan(block, Items.CARROT, Blocks.FARMLAND);
        if (block == Blocks.POTATOES) return new CropPlan(block, Items.POTATO, Blocks.FARMLAND);
        if (block == Blocks.BEETROOTS) return new CropPlan(block, Items.BEETROOT_SEEDS, Blocks.FARMLAND);
        if (block == Blocks.NETHER_WART) return new CropPlan(block, Items.NETHER_WART, Blocks.SOUL_SAND);
        return null;
    }

    public static boolean isMature(BlockState state) {
        if (state.getBlock() == Blocks.NETHER_WART) {
            return state.hasProperty(BlockStateProperties.AGE_3)
                    && state.getValue(BlockStateProperties.AGE_3) == 3;
        }
        return state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state);
    }

    public static boolean isHarvestCandidate(boolean mature, double distanceSquared, double rangeSquared,
                                             boolean visible) {
        return mature && visible && Double.isFinite(distanceSquared) && Double.isFinite(rangeSquared)
                && distanceSquared >= 0 && rangeSquared >= 0 && distanceSquared <= rangeSquared;
    }

    public static boolean mayPlant(boolean cropSpaceEmpty, boolean soilMatches, boolean cropCanSurvive,
                                    boolean seedAvailable, boolean reachable) {
        return cropSpaceEmpty && soilMatches && cropCanSurvive && seedAvailable && reachable;
    }

    public static boolean isBetterTarget(double candidateDistanceSquared, double currentDistanceSquared) {
        return Double.isFinite(candidateDistanceSquared) && candidateDistanceSquared >= 0
                && (Double.isInfinite(currentDistanceSquared) || candidateDistanceSquared < currentDistanceSquared);
    }

    /** End the ray just inside the soil, including short farmland and soul sand shapes. */
    public static double soilAim(VoxelShape shape) {
        return shape.max(Direction.Axis.Y) - 0.01;
    }
}
