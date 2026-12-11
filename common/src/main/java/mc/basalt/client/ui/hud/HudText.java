package mc.basalt.client.ui.hud;

import mc.basalt.client.ui.renderer.UiResources;
import mc.basalt.client.ui.renderer.UiViewport;
import mc.basalt.client.ui.theme.ThemeManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import java.util.List;

/** Shared physical-pixel typography for small HUD text elements. */
public final class HudText {
    private HudText() { }

    public static UiViewport viewport() {
        var window = Minecraft.getInstance().getWindow();
        return UiViewport.of(window.getWidth(), window.getHeight(), window.getScreenWidth(), 1);
    }

    public static float size() { return 16 * ThemeManager.get().getModuleListScale(); }
    public static float lineHeight() { return 25 * ThemeManager.get().getModuleListScale(); }

    public static int width(List<String> lines) {
        float width = (float) lines.stream().mapToDouble(line -> UiResources.font().width(line, size())).max().orElse(0);
        return Math.max(1, (int) Math.ceil(width * Minecraft.getInstance().getWindow().getGuiScaledWidth() / viewport().width()));
    }

    public static int height(int lines) {
        float height = lines <= 0 ? lineHeight() : (lines - 1) * lineHeight() + lineHeight();
        return Math.max(1, (int) Math.ceil(height * Minecraft.getInstance().getWindow().getGuiScaledHeight() / viewport().height()));
    }

    public static void draw(GuiGraphics graphics, int x, int y, List<String> lines, int color) {
        if (lines.isEmpty()) return;
        UiViewport viewport = viewport();
        float sx = viewport.width() / graphics.guiWidth(), sy = viewport.height() / graphics.guiHeight();
        float size = size(), lineHeight = lineHeight();
        float top = y * sy;
        graphics.flush();
        var canvas = UiResources.canvas();
        var font = UiResources.font();
        canvas.begin(viewport);
        try {
            for (int i = 0; i < lines.size(); i++) {
                font.draw(canvas, lines.get(i), x * sx, top + i * lineHeight + (lineHeight - size * 1.45f) / 2,
                        size, color);
            }
        } finally { canvas.end(); }
    }
}
