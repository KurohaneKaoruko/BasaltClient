package mc.basalt.client.utils;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Shared tree and tool checks. Only inspect the world supplied by the acting character. */
public final class TreeHarvest {
    private static final TagKey<Item> TFC_AXES = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("tfc", "axes"));

    private TreeHarvest() { }

    public static boolean usableAxe(ItemStack item, double reserve) {
        return !item.isEmpty() && (item.getItem() instanceof AxeItem || item.is(ItemTags.AXES) || item.is(TFC_AXES))
                && (!item.isDamageableItem() || item.getMaxDamage() - item.getDamageValue() > reserve);
    }

    public static boolean isTrunk(BlockState state) {
        if (state.hasBlockEntity() || !state.getFluidState().isEmpty()) return false;
        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        return !path.contains("stripped") && (path.startsWith("wood/log/") || path.endsWith("_log") || path.endsWith("_stem"))
                && (state.is(BlockTags.LOGS) || path.startsWith("wood/log/") || state.getBlock() instanceof RotatedPillarBlock);
    }

    public static boolean upright(BlockState state) {
        return isTrunk(state) && (!state.hasProperty(BlockStateProperties.AXIS)
                || state.getValue(BlockStateProperties.AXIS) == Direction.Axis.Y);
    }

    public static boolean naturalLeaves(BlockState state) {
        return (state.is(BlockTags.LEAVES) || state.getBlock() instanceof LeavesBlock)
                && (!state.hasProperty(BlockStateProperties.PERSISTENT) || !state.getValue(BlockStateProperties.PERSISTENT));
    }

    public static boolean hasCanopy(Level level, BlockPos trunk, Block type) {
        int count = 0;
        for (int y = 0; y < 32; y++) {
            BlockPos pos = trunk.above(y);
            if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)) break;
            for (BlockPos p : BlockPos.betweenClosed(pos.offset(-1, 0, -1), pos.offset(1, 0, 1))) {
                if (level.hasChunkAt(p) && level.getWorldBorder().isWithinBounds(p) && naturalLeaves(level.getBlockState(p)) && ++count >= 2) return true;
            }
            if (!level.getBlockState(pos).is(type)) break;
        }
        return false;
    }
}
