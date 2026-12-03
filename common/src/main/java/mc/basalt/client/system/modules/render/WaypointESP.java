package mc.basalt.client.system.modules.render;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.Render3DEvent;
import mc.basalt.client.system.config.WaypointManager;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.utils.RenderUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Renders local waypoint markers in the current dimension. */
public final class WaypointESP extends Module {
    private final DoubleSetting range = new DoubleSetting("渲染范围", 128.0, 16.0, 512.0, 16.0);
    private final BooleanSetting tracerLines = new BooleanSetting("连线", false);

    public WaypointESP() {
        super("WaypointESP", "航点标记", "在当前维度标记已保存的航点。", Category.Render);
        addSetting(range);
        addSetting(tracerLines);
    }

    @EventHandler
    public void onRender3D(Render3DEvent event) {
        if (mc.player == null || mc.level == null) return;
        var waypoints = WaypointManager.get().list(WaypointManager.currentWorld(),
                mc.level.dimension().location().toString());
        if (waypoints.isEmpty()) return;

        double renderRange = range.get();
        RenderUtils.begin3D();
        try {
            for (WaypointManager.Waypoint waypoint : waypoints) {
                BlockPos pos = new BlockPos(waypoint.x(), waypoint.y(), waypoint.z());
                double centerX = pos.getX() + 0.5;
                double centerY = pos.getY() + 0.5;
                double centerZ = pos.getZ() + 0.5;
                if (mc.player.distanceToSqr(centerX, centerY, centerZ) > renderRange * renderRange) continue;

                RenderUtils.drawBoxOutline(event.getMatrices(), event.getCamera(), new AABB(pos), 0xFFA060F0);
                RenderUtils.drawLine(event.getMatrices(), event.getCamera(),
                        new Vec3(centerX, centerY, centerZ), new Vec3(centerX, pos.getY() + 4.0, centerZ),
                        0xD0A060F0);
                if (tracerLines.get()) {
                    RenderUtils.drawLine(event.getMatrices(), event.getCamera(),
                            event.getCamera().getPosition(), new Vec3(centerX, centerY, centerZ), 0x90A060F0);
                }
            }
        } finally {
            RenderUtils.end3D();
        }
    }
}
