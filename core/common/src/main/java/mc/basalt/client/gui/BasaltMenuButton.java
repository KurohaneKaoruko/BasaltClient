package mc.basalt.client.gui;

import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.ui.renderer.UiResources;
import mc.basalt.client.ui.renderer.UiViewport;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.function.Supplier;

/** Title-screen entry using the same independent renderer as the panel. */
public class BasaltMenuButton extends AbstractWidget {
    private final Supplier<String> label;
    private final Runnable action;

    public BasaltMenuButton(int x, int y, Screen parent) {
        this(x, y, () -> Lang.get("Basalt 面板", "Basalt panel"),
                () -> Minecraft.getInstance().setScreen(new IndependentUiScreen(IndependentUiScreen.Page.MODULES, parent)));
    }

    protected BasaltMenuButton(int x, int y, Supplier<String> label, Runnable action) {
        super(x, y, menuWidth(), menuHeight(), Component.literal(label.get()));
        this.label = label;
        this.action = action;
    }

    public static int menuWidth() { return guiUnits(128, true); }
    public static int menuHeight() { return guiUnits(28, false); }

    private static int guiUnits(int pixels, boolean horizontal) {
        var window = Minecraft.getInstance().getWindow();
        var viewport = UiViewport.of(window.getWidth(), window.getHeight(), window.getScreenWidth(), 1);
        float ratio = horizontal ? window.getGuiScaledWidth() / viewport.width() : window.getGuiScaledHeight() / viewport.height();
        return Math.max(1, (int) Math.ceil(pixels * ratio));
    }

    @Override
    public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        Minecraft client = Minecraft.getInstance();
        active = Modules.initialized();
        var window = client.getWindow();
        UiViewport viewport = UiViewport.of(window.getWidth(), window.getHeight(), window.getScreenWidth(), 1);
        float sx = viewport.width() / graphics.guiWidth(), sy = viewport.height() / graphics.guiHeight();
        float x = getX() * sx, y = getY() * sy, w = width * sx, h = height * sy;
        graphics.flush();
        var canvas = UiResources.canvas();
        var font = UiResources.font();
        canvas.begin(viewport);
        try {
            canvas.rect(x, y, w, h, 5, isHoveredOrFocused() ? 0xFF292A39 : 0xF2181922);
            canvas.border(x, y, w, h, 5, 1, isHoveredOrFocused() ? ThemeManager.get().accent() : 0xFF4A475B);
            canvas.rect(x + 7, y + 7, 2, h - 14, 1, ThemeManager.get().accent());
            float size = 13;
            String text = font.fit(label.get(), size, w - 22);
            font.draw(canvas, text, x + (w - font.width(text, size)) / 2, y + (h - size * 1.45f) / 2, size, 0xFFF0F0F5);
        } finally { canvas.end(); }
    }

    @Override
    public void onClick(double mouseX, double mouseY) { open(); }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (active && isFocused() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_SPACE)) {
            open();
            return true;
        }
        return false;
    }

    private void open() {
        action.run();
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }
}
