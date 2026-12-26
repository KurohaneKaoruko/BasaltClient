package mc.basalt.client.system.modules.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public final class AutoReplantPolicyTests {
    private static int checks;

    private AutoReplantPolicyTests() {
    }

    public static void main(String[] args) {
        cropPlans();
        maturity();
        harvestGuards();
        plantingGuards();
        targetOrdering();
        System.out.println("AutoReplant policy checks passed: " + checks);
    }

    private static void cropPlans() {
        check(AutoReplantPolicy.cropPlan(Blocks.WHEAT).seed() == Items.WHEAT_SEEDS,
                "Wheat uses wheat seeds");
        check(AutoReplantPolicy.cropPlan(Blocks.CARROTS).seed() == Items.CARROT,
                "Carrots use carrots");
        check(AutoReplantPolicy.cropPlan(Blocks.POTATOES).seed() == Items.POTATO,
                "Potatoes use potatoes");
        check(AutoReplantPolicy.cropPlan(Blocks.BEETROOTS).seed() == Items.BEETROOT_SEEDS,
                "Beetroot uses beetroot seeds");
        check(AutoReplantPolicy.cropPlan(Blocks.NETHER_WART).seed() == Items.NETHER_WART
                        && AutoReplantPolicy.cropPlan(Blocks.NETHER_WART).soil() == Blocks.SOUL_SAND,
                "Nether wart is replanted on soul sand");
        check(AutoReplantPolicy.cropPlan(Blocks.MELON_STEM) == null
                        && AutoReplantPolicy.cropPlan(Blocks.PUMPKIN_STEM) == null,
                "Stems that do not produce harvest drops are not broken as mature crops");
        check(AutoReplantPolicy.cropPlan(Blocks.STONE) == null, "Unmapped blocks are not harvested");
    }

    private static void maturity() {
        check(AutoReplantPolicy.isMature(Blocks.WHEAT.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.CropBlock.AGE, 7)),
                "Only max-age wheat is ready to harvest");
        check(!AutoReplantPolicy.isMature(Blocks.WHEAT.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.CropBlock.AGE, 6)),
                "Immature wheat is preserved");
        check(AutoReplantPolicy.isMature(Blocks.NETHER_WART.defaultBlockState()
                        .setValue(BlockStateProperties.AGE_3, 3)),
                "Max-age nether wart is ready to harvest");
        check(!AutoReplantPolicy.isMature(Blocks.NETHER_WART.defaultBlockState()
                        .setValue(BlockStateProperties.AGE_3, 2)),
                "Immature nether wart is preserved");
    }

    private static void harvestGuards() {
        check(AutoReplantPolicy.isHarvestCandidate(true, 4, 16, true),
                "Visible mature crops inside range may be harvested");
        check(!AutoReplantPolicy.isHarvestCandidate(false, 4, 16, true), "Immature crops are preserved");
        check(!AutoReplantPolicy.isHarvestCandidate(true, 17, 16, true), "Out-of-range crops are skipped");
        check(!AutoReplantPolicy.isHarvestCandidate(true, 4, 16, false), "Occluded crops are skipped");
        check(!AutoReplantPolicy.isHarvestCandidate(true, Double.NaN, 16, true),
                "Invalid distances fail closed");
    }

    private static void plantingGuards() {
        check(AutoReplantPolicy.mayPlant(true, true, true, true, true),
                "An empty crop space with valid soil, seed and reach can be replanted");
        check(!AutoReplantPolicy.mayPlant(false, true, true, true, true), "Occupied crop spaces are preserved");
        check(!AutoReplantPolicy.mayPlant(true, false, true, true, true), "Wrong soil is not planted on");
        check(!AutoReplantPolicy.mayPlant(true, true, false, true, true),
                "Crops are not planted where their block state cannot survive");
        check(!AutoReplantPolicy.mayPlant(true, true, true, false, true), "Missing seeds do not trigger placement");
        check(!AutoReplantPolicy.mayPlant(true, true, true, true, false),
                "Planting is skipped when the soil is not visible and reachable");
    }

    private static void targetOrdering() {
        check(AutoReplantPolicy.isBetterTarget(4, Double.POSITIVE_INFINITY),
                "The first eligible crop becomes the current target");
        check(AutoReplantPolicy.isBetterTarget(3, 4), "A nearer crop takes priority");
        check(!AutoReplantPolicy.isBetterTarget(4, 3), "A farther crop does not replace the nearest target");
        check(!AutoReplantPolicy.isBetterTarget(Double.NaN, 3), "Invalid target distances are ignored");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
