package mc.basalt.client.system.modules.render;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.event.events.Render3DEvent;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.utils.RenderUtils;
import mc.basalt.client.utils.AddonOres;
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
import java.util.HashSet;
import java.util.Set;

public class XRay extends Module {
    private static final Set<Block> ORES = new HashSet<>();
    private static volatile Set<Block> selectedOres = Set.of();
    private final ModeSetting mode = new ModeSetting("矿透模式", "自动兼容",
            new String[]{"自动兼容", "原版剔除", "兼容方框", "兼容填充"}, null, value -> { if (isEnabled()) refreshMode(); });
    private final DoubleSetting radius = new DoubleSetting("矿物范围", 20, 4, 32, 1);
    private final DoubleSetting maximum = new DoubleSetting("矿物显示上限", 128, 16, 256, 16);
    private final DoubleSetting budget = new DoubleSetting("每 Tick 扫描方块", 2048, 256, 4096, 256);
    private final Map<BlockPos, Block> scanned = new LinkedHashMap<>();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private List<BlockPos> visibleOres = List.of();
    private net.minecraft.client.multiplayer.ClientLevel scannedLevel;
    private BlockPos origin;
    private int scanIndex, lastRadius;
    private boolean nativeCulling;

    static {
        ORES.add(Blocks.COAL_ORE);
        ORES.add(Blocks.DEEPSLATE_COAL_ORE);
        ORES.add(Blocks.IRON_ORE);
        ORES.add(Blocks.DEEPSLATE_IRON_ORE);
        ORES.add(Blocks.GOLD_ORE);
        ORES.add(Blocks.DEEPSLATE_GOLD_ORE);
        ORES.add(Blocks.REDSTONE_ORE);
        ORES.add(Blocks.DEEPSLATE_REDSTONE_ORE);
        ORES.add(Blocks.LAPIS_ORE);
        ORES.add(Blocks.DEEPSLATE_LAPIS_ORE);
        ORES.add(Blocks.DIAMOND_ORE);
        ORES.add(Blocks.DEEPSLATE_DIAMOND_ORE);
        ORES.add(Blocks.EMERALD_ORE);
        ORES.add(Blocks.DEEPSLATE_EMERALD_ORE);
        ORES.add(Blocks.NETHER_QUARTZ_ORE);
        ORES.add(Blocks.NETHER_GOLD_ORE);
        ORES.add(Blocks.ANCIENT_DEBRIS);
        ORES.add(Blocks.COPPER_ORE);
        ORES.add(Blocks.DEEPSLATE_COPPER_ORE);
        ORES.add(Blocks.AMETHYST_CLUSTER);
    }

    public XRay() {
        super("XRay", "矿物透视", "自动识别常见性能模组；原版剔除隐藏普通方块，兼容方框/填充独立标记已加载的矿物。", Category.Render);
        addSetting(mode); addSetting(radius); addSetting(maximum); addSetting(budget);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        resetScan();
        rebuildOreSet();
        refreshMode();
    }

    @Override
    public void onDisable() {
        super.onDisable();
        boolean wasNative = nativeCulling;
        nativeCulling = false; BasaltClient.XRAY_ENABLED = false;
        if (wasNative) restoreLight();
        resetScan();
        if (wasNative && mc.level != null && mc.levelRenderer != null) mc.levelRenderer.allChanged();
    }

    public static boolean isOre(Block block) {
        return ORES.contains(block) || selectedOres.contains(block) || AddonOres.contains(block);
    }

    private void refreshMode() {
        boolean useNative = XRayScanPolicy.nativeMode(mode.get(), hasAlternativeRenderer());
        boolean changed = useNative != nativeCulling;
        if (nativeCulling && !useNative) restoreLight();
        nativeCulling = useNative; BasaltClient.XRAY_ENABLED = useNative;
        if (useNative) BasaltClient.FULLBRIGHT_ENABLED = true;
        resetScan();
        if (changed && mc.level != null && mc.levelRenderer != null) mc.levelRenderer.allChanged();
    }

    private boolean hasAlternativeRenderer() {
        if (BasaltClient.PLATFORM == null) return true;
        return BasaltClient.PLATFORM.getLoadedMods().stream().anyMatch(mod ->
                Set.of("sodium", "embeddium", "rubidium", "magnesium", "vintagium", "nvidium").contains(mod.id()));
    }

    private void restoreLight() {
        Module fullbright = Modules.get().getByName("Fullbright");
        BasaltClient.FULLBRIGHT_ENABLED = fullbright != null && fullbright.isEnabled();
    }

    private void rebuildOreSet() {
        Set<Block> ores = new HashSet<>(ORES);
        for (Block block : BuiltInRegistries.BLOCK) {
            if (block.builtInRegistryHolder().tags().anyMatch(tag ->
                    tag.location().getPath().equals("ores") || tag.location().getPath().startsWith("ores/"))) ores.add(block);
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
        if (nativeCulling) return;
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
        if (nativeCulling || mc.player == null || scannedLevel != mc.level || visibleOres.isEmpty()) return;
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
