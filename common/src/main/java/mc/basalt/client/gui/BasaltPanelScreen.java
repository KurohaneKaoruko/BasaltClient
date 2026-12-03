package mc.basalt.client.gui;

import mc.basalt.client.ui.widget.UiKit;
import mc.basalt.client.ui.widget.ClickGuiLayout;
import mc.basalt.client.ui.theme.ThemeManager;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/**
 * 一级设置页的全屏 ClickGUI 布局：共享导航 + 紧凑分区 + 滚动。
 * 子类通过 header()/addWidget()/gap() 以光标方式排列内容，
 * 滚动偏移由基类统一应用，杜绝各页面手写坐标导致的错位。
 */
public abstract class BasaltPanelScreen extends Screen {
    protected int windowX;
    protected int windowY;
    protected int windowWidth = 300;
    protected int contentWidth = 560;

    private record RowWidget(AbstractWidget widget, int baseY) {
    }

    private record RowLabel(String text, int x, int baseY, boolean section) {
    }

    private final List<RowWidget> rows = new ArrayList<>();
    private final List<RowLabel> rowLabels = new ArrayList<>();
    private int cursor;
    private int scrollOffset;
    private int contentTop;
    private int contentBottom;

    protected BasaltPanelScreen(Component title) {
        super(title);
    }

    /** 内容左边缘 x 坐标。 */
    protected int contentX() {
        return windowX + (windowWidth - contentWidth) / 2;
    }

    /** 子类 init 里先调用：初始化窗口与光标。 */
    protected void beginLayout(int windowWidth, int windowHeight) {
        ClickGuiLayout.Frame frame = ClickGuiLayout.frame(this.width, this.height);
        this.windowWidth = Math.max(1, Math.min(Math.max(windowWidth, 760), Math.max(1, this.width - 40)));
        this.windowX = (this.width - this.windowWidth) / 2;
        this.windowY = frame.contentTop();
        this.contentTop = windowY + 38;
        this.contentBottom = Math.max(contentTop + 1, frame.contentBottom());
        this.contentWidth = Math.max(1, Math.min(this.windowWidth, Math.max(1, this.width - 40)));
        this.cursor = contentTop;
        this.scrollOffset = 0;
        rows.clear();
        rowLabels.clear();
        this.clearWidgets();
    }

    /** 分区标题。 */
    protected void header(String text) {
        rowLabels.add(new RowLabel(text, contentX(), cursor, true));
        cursor += 21;
    }

    /** Secondary helper text inside the settings panel. */
    protected void note(String text) {
        rowLabels.add(new RowLabel(text, contentX(), cursor, false));
        cursor += 16;
    }

    /** 添加控件并推进光标。 */
    protected void addWidget(AbstractWidget widget) {
        widget.setX(contentX());
        widget.setY(cursor - scrollOffset);
        rows.add(new RowWidget(widget, cursor));
        addRenderableWidget(widget);
        cursor += widget.getHeight() + 4;
    }

    /** 在当前行添加并排控件（等分内容宽度）。 */
    protected void addRow(List<AbstractWidget> rowWidgets) {
        int n = rowWidgets.size();
        if (n == 0) {
            return;
        }
        int cell = (contentWidth - (n - 1) * 6) / n;
        int baseY = cursor;
        for (int i = 0; i < n; i++) {
            AbstractWidget w = rowWidgets.get(i);
            w.setX(contentX() + i * (cell + 6));
            w.setY(baseY - scrollOffset);
            w.setWidth(cell);
            w.setHeight(Math.max(w.getHeight(), BTN_H));
            rows.add(new RowWidget(w, baseY));
            addRenderableWidget(w);
        }
        cursor += BTN_H + 4;
    }

    private static final int BTN_H = 20;

    protected void gap(int px) {
        cursor += px;
    }

    private int maxScroll() {
        return Math.max(0, cursor - contentBottom);
    }

    private void applyScroll() {
        for (RowWidget row : rows) {
            int y = row.baseY() - scrollOffset;
            row.widget().setY(y);
            row.widget().visible = y + row.widget().getHeight() > contentTop && y < contentBottom;
        }
    }

    /** 绘制窗口框架 + 全部内容。子类在自绘内容之外调用。 */
    protected void renderPanel(GuiGraphics context, int mouseX, int mouseY, float delta) {
        int backdropAlpha = Math.round(ThemeManager.get().getClickGuiBackdropAlpha() * 255);
        context.fill(0, 0, this.width, this.height, backdropAlpha << 24);
        ClickGuiNavigation.render(context, mouseX, mouseY, width, height, selectedPage());
        UiKit.drawText(context, this.title, windowX + 2, windowY + 10, UiKit.TEXT);
        context.fill(windowX, windowY + 27, windowX + windowWidth, windowY + 28,
                ThemeManager.get().accent());

        context.enableScissor(windowX, contentTop, windowX + windowWidth, Math.min(height, contentBottom));
        for (RowLabel label : rowLabels) {
            int ly = label.baseY() - scrollOffset;
            if (ly >= contentTop && ly <= contentBottom) {
                if (label.section()) {
                    context.fill(label.x(), ly, label.x() + contentWidth, ly + 20, 0xD9050507);
                    context.fill(label.x(), ly + 19, label.x() + contentWidth, ly + 20,
                        ThemeManager.get().accent());
                    UiKit.drawText(context, label.text(), label.x() + 8, ly + 4, UiKit.TEXT);
                } else {
                    UiKit.drawText(context, label.text(), label.x(), ly, UiKit.TEXT_DIM);
                }
            }
        }
        super.render(context, mouseX, mouseY, delta);
        context.disableScissor();
    }

    @Override
    public void render(GuiGraphics context, int mouseX, int mouseY, float delta) {
        renderPanel(context, mouseX, mouseY, delta);
    }

    protected abstract int selectedPage();

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int page = ClickGuiNavigation.pageAt(mouseX, mouseY, width, height);
            if (page >= 0) {
                ClickGuiNavigation.open(minecraft, BasaltClickGUI.INSTANCE, page);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** 滚轮。 */
    protected boolean panelScrolled(double verticalAmount) {
        int max = maxScroll();
        if (max > 0) {
            scrollOffset = Mth.clamp(scrollOffset - (int) (verticalAmount * 20), 0, max);
            applyScroll();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (mouseX < windowX || mouseX >= windowX + windowWidth
                || mouseY < contentTop || mouseY >= contentBottom) {
            return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
        }
        return panelScrolled(verticalAmount)
                || super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    /** 滚动到顶部（重建内容后调用）。 */
    protected void resetScroll() {
        scrollOffset = 0;
        applyScroll();
    }

    @Override
    public void renderBackground(GuiGraphics context, int mouseX, int mouseY, float delta) {
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
