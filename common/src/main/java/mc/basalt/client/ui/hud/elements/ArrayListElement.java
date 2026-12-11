package mc.basalt.client.ui.hud.elements;

import mc.basalt.client.gui.HudEditorScreen;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.ui.hud.HudElement;
import mc.basalt.client.ui.renderer.UiResources;
import mc.basalt.client.ui.renderer.UiViewport;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import net.minecraft.client.gui.GuiGraphics;

import java.util.Comparator;
import java.util.List;

public class ArrayListElement extends HudElement {
    public ArrayListElement() { super("ArrayList", Anchor.MIDDLE_RIGHT, -6, 0); }

    private UiViewport viewport() {
        var window = mc.getWindow();
        return UiViewport.of(window.getWidth(), window.getHeight(), window.getScreenWidth(), 1);
    }

    private float size() { return 16 * ThemeManager.get().getModuleListScale(); }
    private float stride() { return 25 * ThemeManager.get().getModuleListScale(); }
    private float rowHeight() { return 24 * ThemeManager.get().getModuleListScale(); }
    private float padding() { return 9 * ThemeManager.get().getModuleListScale(); }

    private List<String> entries() {
        return Modules.get().getAll().stream().filter(Module::isEnabled).map(Lang::moduleDisplayName)
                .sorted(Comparator.comparingDouble((String name) -> UiResources.font().width(name, size())).reversed()
                        .thenComparing(Comparator.naturalOrder())).toList();
    }

    private int visibleRows(int count) {
        return Math.min(count, Math.max(1, (int) ((viewport().height() - 16) / stride())));
    }

    private float contentWidth() {
        float text = (float) entries().stream().mapToDouble(name -> UiResources.font().width(name, size())).max().orElse(96);
        return Math.min(text + padding() * 2 + 3, Math.min(320, viewport().width() * 0.38f));
    }

    @Override
    public void render(GuiGraphics graphics, float tickDelta) {
        List<String> names = entries();
        if (names.isEmpty()) {
            if (!HudEditorScreen.isActive()) return;
            names = List.of(Lang.get("暂无启用模块", "No active modules"));
        }
        UiViewport viewport = viewport();
        float sx = viewport.width() / graphics.guiWidth(), sy = viewport.height() / graphics.guiHeight();
        float left = getX() * sx, top = getY() * sy, width = contentWidth();
        boolean leftAlign = getAnchor() == Anchor.TOP_LEFT || getAnchor() == Anchor.MIDDLE_LEFT || getAnchor() == Anchor.BOTTOM_LEFT;
        int rows = visibleRows(names.size());
        float rowHeight = rowHeight(), stride = stride();
        float height = (rows - 1) * stride + rowHeight;
        graphics.flush();
        var canvas = UiResources.canvas();
        var font = UiResources.font();
        var theme = ThemeManager.get();
        canvas.begin(viewport);
        try {
            if (theme.hudBackground() != 0) canvas.rect(left, top, width, height, 4, theme.hudBackground());
            for (int i = 0; i < rows; i++) {
                String name = rows < names.size() && i == rows - 1
                        ? "+" + (names.size() - rows + 1) + Lang.get(" 个模块", " modules") : names.get(i);
                String fitted = font.fit(name, size(), width - padding() * 2 - 3);
                float textWidth = font.width(fitted, size()), y = top + i * stride;
                float textX = leftAlign ? left + padding() + 2 : left + width - padding() - 3 - textWidth;
                float barX = leftAlign ? left : left + width - 2;
                canvas.rect(barX, y + 4, 2, rowHeight - 8, 1, theme.listColor(i));
                font.draw(canvas, fitted, textX, y + (rowHeight - size() * 1.45f) / 2,
                        size(), 0xFFF0F0F5);
            }
        } finally { canvas.end(); }
    }

    @Override
    public int getWidth() {
        return Math.max(1, (int) Math.ceil(contentWidth() * mc.getWindow().getGuiScaledWidth() / viewport().width()));
    }

    @Override
    public int getHeight() {
        int rows = Math.max(1, visibleRows(entries().size()));
        float height = (rows - 1) * stride() + rowHeight();
        return Math.max(1, (int) Math.ceil(height * mc.getWindow().getGuiScaledHeight() / viewport().height()));
    }
}
