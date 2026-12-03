package mc.basalt.client.system.modules.render;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.Render3DEvent;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.utils.RenderUtils;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.Map;

/** Highlights loaded container block entities without forcing chunk loads. */
public class StorageESP extends Module {
    private final DoubleSetting scanRadius = new DoubleSetting("扫描半径区块", 6.0, 1.0, 12.0, 1.0);
    private final DoubleSetting scanInterval = new DoubleSetting("扫描间隔tick", 40.0, 5.0, 200.0, 5.0);
    private final DoubleSetting range = new DoubleSetting("渲染范围", 96.0, 16.0, 128.0, 8.0);
    private final DoubleSetting maxContainers = new DoubleSetting("最多容器数", 256.0, 16.0, 512.0, 16.0);
    private final BooleanSetting boxes = new BooleanSetting("方框", true);
    private final BooleanSetting fill = new BooleanSetting("填充", false);
    private final BooleanSetting tracerLines = new BooleanSetting("连线", false);
    private final DoubleSetting fillAlpha = new DoubleSetting("填充透明度", 0.18, 0.05, 0.6, 0.05);

    private final Map<BlockPos, Integer> containers = new LinkedHashMap<>();
    private ClientLevel scannedLevel;
    private int timer;

    public StorageESP() {
        super("StorageESP", "容器透视", "扫描已加载区块中的容器并在有效距离内绘制标记。", Category.Render);
        addSetting(scanRadius);
        addSetting(scanInterval);
        addSetting(range);
        addSetting(maxContainers);
        addSetting(boxes);
        addSetting(fill);
        addSetting(tracerLines);
        addSetting(fillAlpha);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        containers.clear();
        scannedLevel = null;
        timer = 0;
    }

    @Override
    public void onDisable() {
        containers.clear();
        scannedLevel = null;
        timer = 0;
        super.onDisable();
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) {
            containers.clear();
            scannedLevel = null;
            return;
        }
        if (scannedLevel != mc.level) {
            scannedLevel = mc.level;
            containers.clear();
            timer = 0;
        }
        if (timer > 0) {
            timer--;
            return;
        }
        timer = scanInterval.get().intValue();
        scanLoadedContainers();
    }

    @EventHandler
    public void onRender3D(Render3DEvent event) {
        if (mc.player == null || mc.level == null || containers.isEmpty()
                || !boxes.get() && !fill.get() && !tracerLines.get()) {
            return;
        }

        double renderRange = range.get();
        RenderUtils.begin3D();
        try {
            for (Map.Entry<BlockPos, Integer> entry : containers.entrySet()) {
                BlockPos pos = entry.getKey();
                double distanceSqr = mc.player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
                if (!StorageESPPolicy.withinRange(distanceSqr, renderRange)) {
                    continue;
                }
                BlockEntity blockEntity = mc.level.getBlockEntity(pos);
                if (!isContainer(blockEntity)) {
                    continue;
                }
                AABB box = new AABB(pos);
                int color = entry.getValue();
                if (fill.get()) {
                    int alpha = (int) (fillAlpha.get() * 255.0);
                    RenderUtils.drawBoxFill(event.getMatrices(), event.getCamera(), box,
                            (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0xFFFFFF));
                }
                if (boxes.get()) {
                    RenderUtils.drawBoxOutline(event.getMatrices(), event.getCamera(), box, color);
                }
                if (tracerLines.get()) {
                    Vec3 eye = event.getCamera().getPosition();
                    RenderUtils.drawLine(event.getMatrices(), event.getCamera(), eye, box.getCenter(), color);
                }
            }
        } finally {
            RenderUtils.end3D();
        }
    }

    private void scanLoadedContainers() {
        containers.clear();
        int centerX = mc.player.blockPosition().getX() >> 4;
        int centerZ = mc.player.blockPosition().getZ() >> 4;
        int radius = StorageESPPolicy.clampRadius(scanRadius.get().intValue(), 12);
        int maximum = Math.max(1, maxContainers.get().intValue());
        double renderRange = range.get();

        for (int chunkX = centerX - radius; chunkX <= centerX + radius && containers.size() < maximum; chunkX++) {
            for (int chunkZ = centerZ - radius; chunkZ <= centerZ + radius && containers.size() < maximum; chunkZ++) {
                LevelChunk chunk = mc.level.getChunkSource().getChunk(chunkX, chunkZ, false);
                if (chunk == null) {
                    continue;
                }
                for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                    BlockEntity blockEntity = entry.getValue();
                    BlockPos pos = entry.getKey();
                    if (!isContainer(blockEntity) || blockEntity.isRemoved()
                            || !StorageESPPolicy.withinRange(
                            mc.player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5), renderRange)) {
                        continue;
                    }
                    containers.put(pos.immutable(), color(blockEntity));
                    if (containers.size() >= maximum) {
                        break;
                    }
                }
            }
        }
    }

    private static boolean isContainer(BlockEntity blockEntity) {
        return blockEntity instanceof BaseContainerBlockEntity || blockEntity instanceof EnderChestBlockEntity;
    }

    private static int color(BlockEntity blockEntity) {
        if (blockEntity instanceof EnderChestBlockEntity) return 0xFFB060FF;
        if (blockEntity instanceof ShulkerBoxBlockEntity) return 0xFFD070E8;
        if (blockEntity instanceof ChestBlockEntity) return 0xFFFFB030;
        if (blockEntity instanceof BarrelBlockEntity) return 0xFFE0A040;
        if (blockEntity instanceof AbstractFurnaceBlockEntity) return 0xFFB0B0B0;
        if (blockEntity instanceof DispenserBlockEntity || blockEntity instanceof HopperBlockEntity) return 0xFF70B0D0;
        return 0xFF80C080;
    }
}
