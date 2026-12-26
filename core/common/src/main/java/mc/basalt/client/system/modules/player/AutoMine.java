package mc.basalt.client.system.modules.player;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.combat.Killaura;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.utils.HotbarSelection;
import mc.basalt.client.utils.AddonOres;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.Set;

public class AutoMine extends Module {
    private static final TagKey<Block> COMMON_ORES = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("c", "ores"));
    private static final Set<Block> ORES = Set.of(Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE,
            Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE, Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE,
            Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE, Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE,
            Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE, Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE,
            Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE, Blocks.NETHER_GOLD_ORE,
            Blocks.NETHER_QUARTZ_ORE, Blocks.ANCIENT_DEBRIS);
    private final ModeSetting mode = new ModeSetting("模式", "智能", "智能", "持续");
    private final DoubleSetting range = new DoubleSetting("范围", 4.5, 1.0, 6.0, 0.1);
    private final BooleanSetting onlyOres = new BooleanSetting("仅矿物", true);
    private final BooleanSetting rotate = new BooleanSetting("旋转视角", true);
    private final BooleanSetting switchTool = new BooleanSetting("自动切工具", true);

    public AutoMine() {
        super("AutoMine", "自动挖掘", "自动挖掘准星方块；智能模式等待可采集工具，持续模式允许徒手挖掘。", Category.Player);
        addSetting(mode); addSetting(range); addSetting(onlyOres); addSetting(rotate); addSetting(switchTool);
    }

    @EventHandler(priority = -10)
    public void onTick(TickEvent.Pre event) {
        BlockHitResult hit = miningTarget();
        if (hit == null) return;
        BlockState state = mc.level.getBlockState(hit.getBlockPos());
        if (switchTool.get()) {
            HotbarSelection.selectSlot(mc, HotbarSelection.bestTool(mc.player, state));
        }
        if (rotate.get()) {
            var direction = hit.getLocation().subtract(mc.player.getEyePosition());
            double horizontal = Math.sqrt(direction.x * direction.x + direction.z * direction.z);
            mc.player.setYRot((float) Math.toDegrees(Math.atan2(direction.z, direction.x)) - 90);
            mc.player.setXRot((float) -Math.toDegrees(Math.atan2(direction.y, horizontal)));
        }
    }

    /** 原版持续挖掘入口调用；不伪造攻击键，因此失去方块目标后不会攻击实体或留下按键状态。 */
    public boolean shouldContinueMining() {
        return isEnabled() && miningTarget() != null && mc.mouseHandler.isMouseGrabbed();
    }

    private BlockHitResult miningTarget() {
        if (mc.player == null || mc.level == null || mc.gameMode == null || mc.screen != null
                || !mc.player.isAlive() || mc.player.isSpectator() || !mc.player.mayBuild()
                || mc.player.isUsingItem() || mc.options.keyUse.isDown() || Killaura.isCombatActive()) return null;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;
        var pos = hit.getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        double reach = Math.min(range.get(), mc.player.blockInteractionRange());
        if (state.isAir() || state.getDestroySpeed(mc.level, pos) < 0 || !mc.level.getWorldBorder().isWithinBounds(pos)
                || mc.player.getEyePosition().distanceToSqr(hit.getLocation()) > reach * reach
                || onlyOres.get() && !isOre(state)) return null;
        int slot = switchTool.get() ? HotbarSelection.bestTool(mc.player, state) : mc.player.getInventory().selected;
        if (mode.get().equals("智能") && !HotbarSelection.canHarvest(mc.player.getInventory().getItem(slot), state)) return null;
        return hit;
    }

    public static boolean isOre(BlockState state) {
        return ORES.contains(state.getBlock()) || AddonOres.contains(state.getBlock()) || state.is(COMMON_ORES)
                || state.is(BlockTags.COAL_ORES) || state.is(BlockTags.IRON_ORES) || state.is(BlockTags.COPPER_ORES)
                || state.is(BlockTags.GOLD_ORES) || state.is(BlockTags.REDSTONE_ORES) || state.is(BlockTags.LAPIS_ORES)
                || state.is(BlockTags.DIAMOND_ORES) || state.is(BlockTags.EMERALD_ORES);
    }
}
