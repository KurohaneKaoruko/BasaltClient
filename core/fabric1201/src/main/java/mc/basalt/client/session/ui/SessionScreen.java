package mc.basalt.client.session.ui;

import mc.basalt.client.gui.IndependentUiScreen;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Session actions share the independent canvas and input dispatch with every Basalt page. */
abstract class SessionScreen extends IndependentUiScreen {
    protected final Screen parent;
    protected int left, top, panelWidth, panelHeight;
    protected static final int ERROR = 0xFFFFB0A8;
    private final String heading;
    private final List<Control> controls = new ArrayList<>();
    private int preferredHeight;

    protected final class Control {
        private final String id;
        private String message;
        private String detail = "";
        private String trailing = "";
        private final int x, y, width;
        private final Runnable action;
        private String tooltip = "";
        private boolean row;
        private boolean selected;
        private boolean primary;
        private int rowHeight = 38;
        public boolean active = true;
        private Control(String message, int x, int y, int width, Runnable action) {
            id = "session:" + controls.size(); this.message = message;
            this.x = x; this.y = y; this.width = width; this.action = action;
        }
        public void setMessage(Component message) { this.message = message.getString(); }
        public void setSelected(boolean selected) { this.selected = selected; }
    }

    protected SessionScreen(Screen parent, String title) {
        super(Page.CUSTOM, parent); this.parent = parent; heading = title;
    }

    protected void layout(int preferredHeight) {
        layout(Math.min(640, Math.round(logicalWidth()) - 40), preferredHeight);
    }

    protected void layout(int preferredWidth, int preferredHeight) {
        super.init();
        this.preferredHeight = preferredHeight;
        panelWidth = Math.min(preferredWidth, Math.round(logicalWidth()) - 40);
        panelHeight = Math.min(preferredHeight, Math.round(logicalHeight()) - 40);
        left = Math.round((logicalWidth() - panelWidth) / 2);
        top = Math.round((logicalHeight() - panelHeight) / 2);
        controls.clear();
    }

    protected int contentWidth() { return panelWidth - 32; }

    protected Control button(String label, int x, int y, int width, Runnable action) {
        Control control = new Control(label, x, y, width, action); controls.add(control); return control;
    }

    protected Control primaryButton(String label, int x, int y, int width, Runnable action) {
        Control control = button(label, x, y, width, action);
        control.primary = true;
        return control;
    }

    protected Control row(String label, String detail, int x, int y, int width, Runnable action) {
        return row(label, detail, "", x, y, width, action);
    }

    protected Control row(String label, String detail, String trailing, int x, int y, int width, Runnable action) {
        Control control = new Control(label, x, y, width, action);
        control.detail = detail;
        control.trailing = trailing;
        control.row = true;
        controls.add(control);
        return control;
    }

    protected Control row(String label, String detail, String trailing, int rowHeight, int x, int y, int width,
                          Runnable action) {
        Control control = row(label, detail, trailing, x, y, width, action);
        control.rowHeight = rowHeight;
        return control;
    }

    protected void tooltip(Control button, String text) { button.tooltip = text; }

    protected void text(GuiGraphics graphics, String text, int x, int y, int width, int color) {
        fit(text, x, y, width, 13, color | 0xFF000000);
    }

    protected void wrapped(GuiGraphics graphics, String text, int x, int y, int width, int height, int color) {
        if (text == null || text.isBlank() || width <= 0) return;
        List<String> lines = typeface.wrap(text, 11, width);
        for (int i = 0; i < Math.min(lines.size(), height / 16); i++) text(lines.get(i), x, y + i * 16, 11, color | 0xFF000000);
    }

    protected void panel(int x, int y, int width, int height, boolean active) {
        canvas.rect(x, y, width, height, 5, active ? 0x40292A42 : 0xFF1B1C24);
        if (active) canvas.border(x, y, width, height, 5, 1, ThemeManager.get().accent());
    }

    protected static String label(String value, int maxLength) {
        if (value == null) return "";
        StringBuilder result = new StringBuilder();
        value.codePoints().filter(codePoint -> !Character.isISOControl(codePoint) && codePoint != 0xA7)
                .limit(maxLength).forEach(result::appendCodePoint);
        return result.toString();
    }

    @Override protected final void renderCustom(GuiGraphics graphics) {
        if (left != Math.round((logicalWidth() - panelWidth) / 2) || top != Math.round((logicalHeight() - panelHeight) / 2)
                || panelHeight != Math.min(preferredHeight, Math.round(logicalHeight()) - 40)) rebuildWidgets();
        canvas.rect(0, 0, logicalWidth(), logicalHeight(), 0, 0x8A0C0E14);
        canvas.shadow(left, top + 8, panelWidth, panelHeight, 12, 16, 0x70000000);
        canvas.rect(left, top, panelWidth, panelHeight, 10, 0xFC14151B);
        canvas.border(left, top, panelWidth, panelHeight, 10, 1, 0xFF2A2B36);
        text(heading, left + 16, top + 6, 16, 0xFFF0F0F5);
        canvas.rect(left + 16, top + 29, contentWidth(), 1, 0, 0xFF2A2B36);
        renderContents(graphics, 0, 0, 0);
        for (Control control : List.copyOf(controls)) {
            if (control.row) selectableRow(control.id, control.message, control.detail, control.trailing, control.x, control.y,
                    control.width, control.rowHeight, control.selected, control.active,
                    () -> { if (control.active) control.action.run(); });
            else if (control.active) button(control.id, control.message, control.x, control.y, control.width, 23, control.primary,
                    () -> { if (control.active) control.action.run(); });
            else {
                canvas.rect(control.x, control.y, control.width, 23, 4, 0xFF1A1B22);
                String value = typeface.fit(control.message, 11, control.width - 12);
                text(value, control.x + (control.width - typeface.width(value, 11)) / 2, control.y + 3, 11, 0xFF686C80);
            }
        }
    }

    protected abstract void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float delta);

    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return SessionUi.queueScreenShortcut(this, keyCode, scanCode) || super.keyPressed(keyCode, scanCode, modifiers);
    }

    final void closeToOrigin() {
        minecraft.setScreen(originScreen());
    }

    protected final Screen originScreen() {
        Screen origin = parent;
        while (origin instanceof SessionScreen screen) origin = screen.parent;
        return origin;
    }

    protected static String doneLabel() { return Lang.get("完成", "Done"); }
}
