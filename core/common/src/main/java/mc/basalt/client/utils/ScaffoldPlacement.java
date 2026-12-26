package mc.basalt.client.utils;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 铺路只规划配置范围内的目标格；点击相邻实心面的中心来放置到目标格。 */
public final class ScaffoldPlacement {
    private ScaffoldPlacement() {
    }

    public static List<BlockPos> targets(double x, int feetY, double z, int offset, int layers) {
        if (offset < 1 || offset > 4 || layers < 1 || layers > 4) {
            throw new IllegalArgumentException("Scaffold offset and layers must be between 1 and 4");
        }
        BlockPos top = BlockPos.containing(x, feetY, z).below(offset);
        List<BlockPos> positions = new ArrayList<>();
        for (int layer = 0; layer < layers; layer++) {
            positions.add(top.below(layer));
        }
        return List.copyOf(positions);
    }

    public static boolean isBuildingBlock(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem item)) {
            return false;
        }
        Block block = item.getBlock();
        BlockState state = block.defaultBlockState();
        return !(block instanceof FallingBlock) && !state.hasBlockEntity() && !opensMenu(block)
                && block != Blocks.TNT && block != Blocks.MAGMA_BLOCK
                && state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    /** Only ordinary, dry floor blocks may be broken. Air and replaceable plants use normal placement. */
    public static boolean canReplaceFloor(BlockGetter world, BlockPos target, ItemStack held) {
        BlockState floor = world.getBlockState(target);
        return isBuildingBlock(held) && !floor.is(((BlockItem) held.getItem()).getBlock())
                && !floor.canBeReplaced() && floor.getFluidState().isEmpty()
                && !floor.hasBlockEntity() && !opensMenu(floor.getBlock())
                && floor.getDestroySpeed(world, target) >= 0 && floor.isFaceSturdy(world, target, Direction.UP);
    }

    /** 优先当前可用方块，其次继续扫描其余快捷栏；空格与非方块不会阻断查找。 */
    public static List<Integer> blockSlots(List<ItemStack> hotbar, int selected, boolean autoSwitch) {
        List<Integer> slots = new ArrayList<>();
        if (selected >= 0 && selected < hotbar.size() && isBuildingBlock(hotbar.get(selected))) {
            slots.add(selected);
        }
        if (autoSwitch) {
            for (int slot = 0; slot < Math.min(9, hotbar.size()); slot++) {
                if (slot != selected && isBuildingBlock(hotbar.get(slot))) {
                    slots.add(slot);
                }
            }
        }
        return slots;
    }

    public static List<BlockHitResult> supportFaces(BlockGetter world, BlockPos target, Vec3 eye, double reach) {
        List<BlockHitResult> hits = new ArrayList<>();
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = target.relative(direction);
            Direction face = direction.getOpposite();
            BlockState state = world.getBlockState(neighbor);
            if (state.canBeReplaced() || state.hasBlockEntity() || opensMenu(state.getBlock())
                    || !state.isFaceSturdy(world, neighbor, face)) {
                continue;
            }
            Vec3 hit = Vec3.atCenterOf(neighbor).add(Vec3.atLowerCornerOf(face.getNormal()).scale(0.5));
            if (eye.distanceToSqr(hit) <= reach * reach) {
                hits.add(new BlockHitResult(hit, face, neighbor, false));
            }
        }
        hits.sort(Comparator.comparingDouble(hit -> eye.distanceToSqr(hit.getLocation())));
        return hits;
    }

    private static boolean opensMenu(Block block) {
        return block == Blocks.CRAFTING_TABLE || block == Blocks.CARTOGRAPHY_TABLE
                || block == Blocks.SMITHING_TABLE || block == Blocks.LOOM
                || block == Blocks.STONECUTTER || block == Blocks.RESPAWN_ANCHOR
                || block == Blocks.COMPOSTER || block == Blocks.NOTE_BLOCK || block instanceof AnvilBlock;
    }
}
