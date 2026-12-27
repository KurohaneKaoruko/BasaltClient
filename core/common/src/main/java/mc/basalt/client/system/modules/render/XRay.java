package mc.basalt.client.system.modules.render;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.event.events.Render3DEvent;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.utils.RenderUtils;
import mc.basalt.client.utils.AddonOres;
import mc.basalt.client.utils.OreBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.AABB;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.material.Fluids;
import java.util.HashSet;
import java.util.Set;

public class XRay extends Module {
    private static volatile Set<Block> selectedOres = Set.of();
    private record Terrain(boolean lava, boolean water, boolean bedrock) {}
    private static volatile Terrain terrain;
    private final ModeSetting mode = new ModeSetting("矿透模式", "自动兼容",
            new String[]{"自动兼容", "原版剔除", "兼容方框", "兼容填充"}, null, value -> { if (isEnabled()) refreshMode(); });
    private final BooleanSetting lava = keepSetting("保留熔岩 / Show lava", true);
    private final BooleanSetting water = keepSetting("保留水 / Show water", false);
    private final BooleanSetting bedrock = keepSetting("保留基岩 / Show bedrock", false);
    private final DoubleSetting radius = new DoubleSetting("矿物范围", 20, 4, 32, 1, this::markers, null);
    private final DoubleSetting maximum = new DoubleSetting("矿物显示上限", 128, 16, 256, 16, this::markers, null);
    private final DoubleSetting budget = new DoubleSetting("每 Tick 扫描方块", 2048, 256, 4096, 256, this::markers, null);
    private final Map<BlockPos, Block> scanned = new LinkedHashMap<>();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private List<BlockPos> visibleOres = List.of();
    private net.minecraft.client.multiplayer.ClientLevel scannedLevel;
    private BlockPos origin;
    private int scanIndex, lastRadius;

    public XRay() {
        super("XRay", "矿物透视", "隐藏地形并保留矿石原有纹理，支持原版、Sodium 和 Embeddium。自动兼容模式可保留熔岩、水或基岩。", Category.Render);
        addSetting(mode); addSetting(lava); addSetting(water); addSetting(bedrock);
        addSetting(radius); addSetting(maximum); addSetting(budget);
    }

    private boolean markers() { return !XRayScanPolicy.cullsTerrain(mode.get()); }

    private BooleanSetting keepSetting(String name, boolean initial) {
        return new BooleanSetting(name, initial, () -> "自动兼容".equals(mode.get()),
                value -> { if (isEnabled() && "自动兼容".equals(mode.get())) refreshMode(); });
    }

    @Override
    public void onEnable() {
        super.onEnable();
        rebuildOreSet();
        refreshMode();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        refreshMode();
    }

    public static boolean isOre(Block block) {
        return block == Blocks.AMETHYST_CLUSTER || selectedOres.contains(block) || AddonOres.contains(block)
                || selectedOres.isEmpty() && OreBlocks.isOre(block.defaultBlockState());
    }

    /** Only called on render snapshots. Never change the live level, collision shapes or targeting. */
    public static BlockState renderState(BlockState state) {
        Terrain filter = terrain;
        if (filter == null || state.isAir() || isOre(state.getBlock())) return state;
        if (filter.bedrock && state.is(Blocks.BEDROCK)) return state;
        if (filter.lava || filter.water) {
            var fluid = state.getFluidState();
            if (!fluid.isEmpty() && (filter.lava && (fluid.getType().isSame(Fluids.LAVA) || fluid.is(FluidTags.LAVA))
                    || filter.water && (fluid.getType().isSame(Fluids.WATER) || fluid.is(FluidTags.WATER)))) {
                return fluid.createLegacyBlock();
            }
        }
        return Blocks.AIR.defaultBlockState();
    }

    private void refreshMode() {
        boolean auto = "自动兼容".equals(mode.get());
        Terrain next = isEnabled() && !markers()
                ? new Terrain(auto && lava.get(), auto && water.get(), auto && bedrock.get()) : null;
        boolean changed = !java.util.Objects.equals(terrain, next);
        terrain = next;
        BasaltClient.XRAY_ENABLED = next != null;
        resetScan();
        if (changed && mc != null && mc.level != null && mc.levelRenderer != null) mc.levelRenderer.allChanged();
    }

    private void rebuildOreSet() {
        Set<Block> ores = new HashSet<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (OreBlocks.isOre(block.defaultBlockState())) ores.add(block);
        }
        // Chunk builders may read this on worker threads: publish one immutable snapshot.
        selectedOres = Set.copyOf(ores);
    }

    private void resetScan() {
        scanned.clear(); visibleOres = List.of(); scannedLevel = null; origin = null; scanIndex = 0;
    }

    @EventHandler
    public void tick(TickEvent.Post event) {
        if (mc.level == null || mc.player == null) { resetScan(); return; }
        if (scannedLevel != mc.level) {
            resetScan(); scannedLevel = mc.level; rebuildOreSet();
        }
        if (terrain != null) return;
        int range = radius.get().intValue();
        BlockPos center = mc.player.blockPosition();
        if (origin == null || range != lastRadius || origin.distSqr(center) > 16) {
            scanned.clear(); origin = center; scanIndex = 0; lastRadius = range;
        }
        scanned.entrySet().removeIf(entry -> !withinRange(entry.getKey(), range) || loadedBlock(entry.getKey()) != entry.getValue());
        int side = range * 2 + 1, volume = side * side * side;
        for (int examined = 0; examined < budget.get().intValue(); examined++) {
            int index = scanIndex++;
            cursor.set(origin.getX() + XRayScanPolicy.centeredOffset(index % side),
                    origin.getY() + XRayScanPolicy.centeredOffset(index / (side * side)),
                    origin.getZ() + XRayScanPolicy.centeredOffset(index / side % side));
            if (withinRange(cursor, range)) {
                Block block = loadedBlock(cursor);
                if (block != null && isOre(block) && scanned.size() < XRayScanPolicy.MAX_CACHED_ORES) scanned.put(cursor.immutable(), block);
            }
            if (scanIndex == volume) { scanIndex = 0; break; }
        }
        visibleOres = scanned.keySet().stream().sorted(Comparator.comparingDouble(this::distance))
                .limit(maximum.get().intValue()).toList();
    }

    private boolean withinRange(BlockPos pos, int range) { return distance(pos) <= (double) range * range; }
    private double distance(BlockPos pos) { return mc.player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5); }

    private Block loadedBlock(BlockPos pos) {
        if (pos.getY() < mc.level.getMinBuildHeight() || pos.getY() >= mc.level.getMaxBuildHeight()) return null;
        var chunk = mc.level.getChunkSource().getChunk(pos.getX() >> 4, pos.getZ() >> 4, false);
        return chunk == null ? null : chunk.getBlockState(pos).getBlock();
    }

    @EventHandler
    public void render(Render3DEvent event) {
        if (terrain != null || mc.player == null || scannedLevel != mc.level || visibleOres.isEmpty()) return;
        boolean fill = mode.get().equals("兼容填充");
        List<AABB> boxes = new ArrayList<>(visibleOres.size());
        for (BlockPos pos : visibleOres) boxes.add(new AABB(pos).inflate(0.002));
        RenderUtils.begin3D();
        try {
            // One GPU submission per mode, rather than a draw call per ore.
            RenderUtils.drawBoxes(event.getMatrices(), event.getCamera(), boxes, fill ? 0x483FD9DD : 0xDF3FD9DD, fill);
        } finally { RenderUtils.end3D(); }
    }
}
