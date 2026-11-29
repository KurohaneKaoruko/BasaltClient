package mc.basalt.client.utils;

import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 世界空间 3D 渲染工具（26.3 Gizmo 版）：方框、填充、连线。
 * 26.3 移除了即时渲染管线（Tesselator/RenderSystem.setShader 等），
 * 官方改为 Gizmo 系统：直接提交世界坐标，由引擎统一渲染。
 */
public final class RenderUtils {
    private RenderUtils() {
    }

    /** 兼容旧调用：Gizmo 由引擎收集，无需手动开关状态。 */
    public static void begin3D() {
    }

    /** 兼容旧调用。 */
    public static void end3D() {
    }

    /** 绘制方框轮廓（12 条边）。box 为世界坐标。 */
    public static void drawBoxOutline(Object matrices, Object camera, AABB box, int argb) {
        Gizmos.cuboid(box, GizmoStyle.stroke(argb)).setAlwaysOnTop();
    }

    /** 绘制半透明填充方框。 */
    public static void drawBoxFill(Object matrices, Object camera, AABB box, int argb) {
        Gizmos.cuboid(box, GizmoStyle.fill(argb)).setAlwaysOnTop();
    }

    /** 绘制连线（世界坐标）。 */
    public static void drawLine(Object matrices, Object camera, Vec3 from, Vec3 to, int argb) {
        Gizmos.line(from, to, argb).setAlwaysOnTop();
    }
}
