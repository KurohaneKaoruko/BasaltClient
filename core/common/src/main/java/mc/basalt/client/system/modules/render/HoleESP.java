package mc.basalt.client.system.modules.render;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.Render3DEvent;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.utils.RenderUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Marks safe, one-block-wide holes using only already-loaded client chunks. */
public class HoleESP extends Module {
    private static final int VERTICAL_SCAN_RADIUS = 3;

    private final DoubleSetting scanRadius = new DoubleSetting("扫描半径", 8.0, 1.0, 12.0, 1.0);
    private final DoubleSetting renderRange = new DoubleSetting("渲染距离", 48.0, 8.0, 128.0, 4.0);
    private final DoubleSetting scanBudget = new DoubleSetting("扫描预算", HoleESPPolicy.MAX_SCAN_CANDIDATES, 128.0,
            HoleESPPolicy.MAX_SCAN_CANDIDATES, 128.0);
    private final ModeSetting color = new ModeSetting("颜色", "青色", "青色", "绿色", "紫色", "橙色");

    private final List<BlockPos> holes = new ArrayList<>();
    private final Map<Long, LevelChunk> loadedChunks = new HashMap<>();
    private net.minecraft.client.multiplayer.ClientLevel scannedLevel;
    private int scanTimer;

    public HoleESP() {
        super("HoleESP", "洞穴透视", "标记附近已加载区块中的安全单格坑洞。", Category.Render);
        addSetting(scanRadius);
        addSetting(renderRange);
        addSetting(scanBudget);
        addSetting(color);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        holes.clear();
        loadedChunks.clear();
        scannedLevel = null;
        scanTimer = 0;
    }

    @Override
    public void onDisable() {
        holes.clear();
        loadedChunks.clear();
        scannedLevel = null;
        scanTimer = 0;
        super.onDisable();
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) {
            holes.clear();
            loadedChunks.clear();
            scannedLevel = null;
            return;
        }
        if (scannedLevel != mc.level) {
            scannedLevel = mc.level;
            holes.clear();
            loadedChunks.clear();
            scanTimer = 0;
        }
        if (scanTimer > 0) {
            scanTimer--;
            return;
        }
        scanTimer = 10;
        scanLoadedHoles();
    }

    @EventHandler
    public void onRender3D(Render3DEvent event) {
        if (mc.player == null || mc.level == null || holes.isEmpty()) {
            return;
        }

        double range = renderRange.get();
        int outline = colorArgb();
        RenderUtils.begin3D();
        try {
            for (BlockPos pos : holes) {
                double distanceSqr = mc.player.distanceToSqr(
                        pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5);
                if (HoleESPPolicy.withinRange(distanceSqr, range)) {
                    RenderUtils.drawBoxOutline(event.getMatrices(), event.getCamera(),
                            new AABB(pos.getX(), pos.getY(), pos.getZ(),
                                    pos.getX() + 1.0, pos.getY() + 2.0, pos.getZ() + 1.0), outline);
                }
            }
        } finally {
            RenderUtils.end3D();
        }
    }

    private void scanLoadedHoles() {
        holes.clear();
        loadedChunks.clear();
        BlockPos playerPos = mc.player.blockPosition();
        int radius = HoleESPPolicy.clampRadius(scanRadius.get().intValue());
        int budget = HoleESPPolicy.clampScanBudget(scanBudget.get().intValue());
        double range = renderRange.get();
        if (radius == 0 || budget == 0 || !Double.isFinite(range)
                || range < 0.0 || range > HoleESPPolicy.MAX_RENDER_RANGE) {
            return;
        }

        int examined = 0;
        for (int verticalStep = 0; verticalStep <= VERTICAL_SCAN_RADIUS * 2; verticalStep++) {
            int dy = centeredOffset(verticalStep);
            for (int xStep = 0; xStep <= radius * 2; xStep++) {
                int dx = centeredOffset(xStep);
                for (int zStep = 0; zStep <= radius * 2; zStep++) {
                    int dz = centeredOffset(zStep);
                    if (!HoleESPPolicy.withinScanRadius(dx, dy, dz, radius, VERTICAL_SCAN_RADIUS)) {
                        continue;
                    }
                    if (!HoleESPPolicy.hasBudget(examined, budget)) {
                        return;
                    }
                    examined++;

                    BlockPos candidate = playerPos.offset(dx, dy, dz);
                    double distanceSqr = mc.player.distanceToSqr(
                            candidate.getX() + 0.5, candidate.getY() + 1.0, candidate.getZ() + 0.5);
                    if (!HoleESPPolicy.withinRange(distanceSqr, range)) {
                        continue;
                    }

                    HoleESPPolicy.HoleType type = classifyLoadedHole(candidate);
                    if (type != HoleESPPolicy.HoleType.NONE) {
                        holes.add(candidate.immutable());
                    }
                }
            }
        }
    }

    private HoleESPPolicy.HoleType classifyLoadedHole(BlockPos feet) {
        int minY = mc.level.getMinBuildHeight();
        int maxY = mc.level.getMaxBuildHeight();
        if (feet.getY() <= minY || feet.getY() + 1 >= maxY) {
            return HoleESPPolicy.HoleType.NONE;
        }

        BlockState feetState = loadedState(feet);
        BlockState headState = loadedState(feet.above());
        BlockState floorState = loadedState(feet.below());
        if (feetState == null || headState == null || floorState == null
                || !feetState.isAir() || !headState.isAir()
                || !floorState.isFaceSturdy(mc.level, feet.below(), Direction.UP)) {
            return HoleESPPolicy.HoleType.NONE;
        }

        BlockPos north = feet.north();
        BlockPos east = feet.east();
        BlockPos south = feet.south();
        BlockPos west = feet.west();
        BlockState northLower = loadedState(north);
        BlockState northUpper = loadedState(north.above());
        BlockState eastLower = loadedState(east);
        BlockState eastUpper = loadedState(east.above());
        BlockState southLower = loadedState(south);
        BlockState southUpper = loadedState(south.above());
        BlockState westLower = loadedState(west);
        BlockState westUpper = loadedState(west.above());
        if (northLower == null || northUpper == null || eastLower == null || eastUpper == null
                || southLower == null || southUpper == null || westLower == null || westUpper == null) {
            return HoleESPPolicy.HoleType.NONE;
        }

        boolean nLow = northLower.isFaceSturdy(mc.level, north, Direction.SOUTH);
        boolean nHigh = northUpper.isFaceSturdy(mc.level, north.above(), Direction.SOUTH);
        boolean eLow = eastLower.isFaceSturdy(mc.level, east, Direction.WEST);
        boolean eHigh = eastUpper.isFaceSturdy(mc.level, east.above(), Direction.WEST);
        boolean sLow = southLower.isFaceSturdy(mc.level, south, Direction.NORTH);
        boolean sHigh = southUpper.isFaceSturdy(mc.level, south.above(), Direction.NORTH);
        boolean wLow = westLower.isFaceSturdy(mc.level, west, Direction.EAST);
        boolean wHigh = westUpper.isFaceSturdy(mc.level, west.above(), Direction.EAST);
        boolean resistant = isResistant(floorState) && isResistant(northLower) && isResistant(northUpper)
                && isResistant(eastLower) && isResistant(eastUpper)
                && isResistant(southLower) && isResistant(southUpper)
                && isResistant(westLower) && isResistant(westUpper);

        return HoleESPPolicy.classify(floorState.isFaceSturdy(mc.level, feet.below(), Direction.UP),
                nLow, nHigh, eLow, eHigh, sLow, sHigh, wLow, wHigh,
                feetState.isAir(), headState.isAir(), resistant);
    }

    /** Returns null for an unavailable chunk; the false flag never requests a chunk load. */
    private BlockState loadedState(BlockPos pos) {
        int chunkX = pos.getX() >> 4;
        int chunkZ = pos.getZ() >> 4;
        long key = ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
        if (!loadedChunks.containsKey(key)) {
            loadedChunks.put(key, mc.level.getChunkSource().getChunk(chunkX, chunkZ, false));
        }
        LevelChunk chunk = loadedChunks.get(key);
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    private static boolean isResistant(BlockState state) {
        return state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK);
    }

    private static int centeredOffset(int step) {
        if (step == 0) {
            return 0;
        }
        int magnitude = (step + 1) / 2;
        return step % 2 == 1 ? magnitude : -magnitude;
    }

    private int colorArgb() {
        return switch (color.get()) {
            case "绿色" -> 0xB060E090;
            case "紫色" -> 0xB09070D0;
            case "橙色" -> 0xB0E0A060;
            default -> 0xB060D0D0;
        };
    }
}
