package mc.basalt.client.utils;

import net.minecraft.client.gui.GuiGraphics;

/**
 * GUI 绘制小工具（Mojang 映射下 GuiGraphics 无直接边框方法）。
 */
public final class GuiUtil {
    private GuiUtil() {
    }

    /**
     * 绘制 1px 边框。
     * 参数语义同原版 Yarn 的 drawBorder：(x, y) 为左上角，width/height 为尺寸。
     */
    public static void border(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + 1, color);                    // 上
        graphics.fill(x, y + height - 1, x + width, y + height, color);  // 下
        graphics.fill(x, y + 1, x + 1, y + height - 1, color);           // 左
        graphics.fill(x + width - 1, y + 1, x + width, y + height, color); // 右
    }

    public static void roundedFill(GuiGraphics graphics, int x, int y, int width, int height, int radius, int color) {
        if (width <= 0 || height <= 0) return;
        int boundedRadius = Math.max(0, Math.min(radius, Math.min(width, height) / 2));
        graphics.fill(x, y + boundedRadius, x + width, y + height - boundedRadius, color);
        for (int row = 0; row < boundedRadius; row++) {
            double distance = boundedRadius - row - 0.5;
            int inset = (int) Math.ceil(boundedRadius - Math.sqrt(boundedRadius * boundedRadius - distance * distance));
            graphics.fill(x + inset, y + row, x + width - inset, y + row + 1, color);
            graphics.fill(x + inset, y + height - row - 1, x + width - inset, y + height - row, color);
        }
    }
}
