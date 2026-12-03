package mc.basalt.client.gui;

import mc.basalt.client.system.config.PresetManager;
import mc.basalt.client.ui.notifications.NotificationManager;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.ui.widget.ClickGuiLayout;
import mc.basalt.client.ui.widget.UiKit;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * 配置预设管理面板：列表加载、命名保存当前配置、删除、关闭。
 */
public class PresetScreen extends Screen {
    private static final int ROW_BG = UiKit.BG_PANEL;
    private static final int ROW_BG_HOVER = UiKit.BG_PANEL_HOVER;

    private static final int ROW_HEIGHT = 24;
    private static final int CONTENT_WIDTH = 760;

    private final Screen parent;
    private final ThemeManager theme = ThemeManager.get();

    private int windowX;
    private int windowY;
    private int windowWidth = 500;
    private int scrollOffset;

    private EditBox nameBox;

    private int contentWidth() {
        return Math.max(1, Math.min(CONTENT_WIDTH, windowWidth));
    }

    private int contentX() {
        return windowX + (windowWidth - contentWidth()) / 2;
    }

    private int saveWidth() {
        return Math.min(126, contentWidth());
    }

    public PresetScreen(Screen parent) {
        super(Component.literal(Lang.get("配置预设", "Config Presets")));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.windowWidth = Math.max(1, Math.min(CONTENT_WIDTH, this.width - 40));
        this.windowX = (this.width - windowWidth) / 2;
        this.windowY = ClickGuiLayout.frame(width, height).contentTop();
        scrollOffset = 0;

        clearWidgets();
        int x = contentX();
        int by = listBottom() + 12;

        nameBox = new EditBox(this.font, x, by, Math.max(1, contentWidth() - saveWidth() - 8), 20,
                Component.literal(Lang.get("预设名", "Name")));
        nameBox.setMaxLength(32);
        nameBox.setFormatter((value, position) -> UiKit.styled(value).getVisualOrderText());
        nameBox.setHint(UiKit.styled(Lang.get("输入新预设名称...", "New preset name...")));
        this.addRenderableWidget(nameBox);
    }

    private int pageBottom() {
        return ClickGuiLayout.frame(width, height).contentBottom();
    }

    private int listTop() {
        return windowY + 54;
    }

    private int listBottom() {
        return Math.max(listTop() + 1, pageBottom() - 44);
    }

    private int rowY(int index) {
        return listTop() + 4 + index * (ROW_HEIGHT + 3) - scrollOffset;
    }

    private int maxScroll(List<String> presets) {
        int content = presets.size() * (ROW_HEIGHT + 3) + 4;
        int view = listBottom() - listTop();
        return Math.max(0, content - view);
    }

    @Override
    public void render(GuiGraphics context, int mouseX, int mouseY, float delta) {
        int backdropAlpha = Math.round(theme.getClickGuiBackdropAlpha() * 255);
        context.fill(0, 0, width, height, backdropAlpha << 24);
        ClickGuiNavigation.render(context, mouseX, mouseY, width, height, 3);
        UiKit.drawText(context, this.title, windowX + 2, windowY + 8, UiKit.TEXT);
        context.fill(windowX, windowY + 27, windowX + windowWidth, windowY + 28, theme.accent());

        int x = contentX();
        int contentWidth = contentWidth();
        List<String> presets = PresetManager.list();
        scrollOffset = Mth.clamp(scrollOffset, 0, maxScroll(presets));
        String active = PresetManager.getActivePreset();
        UiKit.drawText(context,
                UiKit.fitText(Lang.get(presets.size() + " 个预设 · 点击应用 · 右键删除",
                        presets.size() + " presets · Click to apply · Right-click to delete"), contentWidth),
                x, windowY + 34, UiKit.TEXT_DIM);

        // 预设列表（裁剪，防止溢出）
        context.enableScissor(windowX + 2, listTop(), windowX + windowWidth - 2, listBottom());
        if (presets.isEmpty()) {
            UiKit.drawCenteredText(context, UiKit.fitText(
                            Lang.get("暂无预设 · 在下方输入名称保存当前配置", "No presets yet · Type a name below"),
                            Math.max(1, contentWidth - 20)),
                    windowX + windowWidth / 2, listTop() + 24, UiKit.TEXT_DIM);
        }

        for (int i = 0; i < presets.size(); i++) {
            int ry = rowY(i);
            String name = presets.get(i);
            boolean isActive = name.equals(active);
            boolean hover = mouseY >= listTop() && mouseY < listBottom()
                    && mouseX >= x && mouseX <= x + contentWidth && mouseY >= ry && mouseY <= ry + ROW_HEIGHT;
            boolean hoverDelete = hoverDelete(name, presets, mouseX, mouseY, x);

            context.fill(x, ry, x + contentWidth, ry + ROW_HEIGHT,
                    hover ? ROW_BG_HOVER : ROW_BG);
            context.fill(x, ry + ROW_HEIGHT - 1, x + contentWidth, ry + ROW_HEIGHT,
                    isActive || hover ? theme.accent() : UiKit.BORDER);
            if (isActive) {
                context.fill(x, ry, x + 3, ry + ROW_HEIGHT, theme.accent());
            }

            String label = isActive ? name + "  (" + Lang.get("当前", "active") + ")" : name;
            label = UiKit.fitText(label, Math.max(1, contentWidth - 42));
            UiKit.drawText(context, label, x + 12, ry + (ROW_HEIGHT - UiKit.UI_LINE_HEIGHT) / 2,
                    isActive ? 0xFFF1F4FA : UiKit.TEXT);

            int delX = x + contentWidth - 20;
            UiKit.drawText(context, "×", delX, ry + (ROW_HEIGHT - UiKit.UI_LINE_HEIGHT) / 2,
                    hoverDelete ? 0xFFFF7777 : 0xFF9AA7B9);
        }
        context.disableScissor();

        // 底部：输入框 + 保存按钮
        int by = listBottom() + 12;
        int saveWidth = saveWidth();
        boolean hoverSave = mouseX >= x + contentWidth - saveWidth && mouseX <= x + contentWidth && mouseY >= by && mouseY <= by + 20;
        context.fill(x + contentWidth - saveWidth, by, x + contentWidth, by + 20, hoverSave ? ROW_BG_HOVER : ROW_BG);
        context.fill(x + contentWidth - saveWidth, by + 19, x + contentWidth, by + 20,
                hoverSave ? theme.accent() : UiKit.BORDER);
        String save = Lang.get("保存为预设", "Save preset");
        save = UiKit.fitText(save, Math.max(1, saveWidth - 8));
        UiKit.drawCenteredText(context, save, x + contentWidth - saveWidth / 2,
                by + (20 - UiKit.UI_LINE_HEIGHT) / 2, UiKit.TEXT);

        super.render(context, mouseX, mouseY, delta);
    }

    private boolean hoverDelete(String name, List<String> presets, double mouseX, double mouseY, int x) {
        int i = presets.indexOf(name);
        if (i < 0) {
            return false;
        }
        int ry = rowY(i);
        int delX = x + contentWidth() - 20;
        return mouseX >= delX && mouseX <= delX + 12 && mouseY >= ry && mouseY <= ry + ROW_HEIGHT;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int page = ClickGuiNavigation.pageAt(mouseX, mouseY, width, height);
            if (page >= 0) {
                ClickGuiNavigation.open(minecraft, BasaltClickGUI.INSTANCE, page);
                return true;
            }
        }

        int x = contentX();
        int contentWidth = contentWidth();
        int saveWidth = saveWidth();
        List<String> presets = PresetManager.list();

        // 保存按钮
        int by = listBottom() + 12;
        if (button == 0 && mouseX >= x + contentWidth - saveWidth && mouseX <= x + contentWidth
                && mouseY >= by && mouseY <= by + 20) {
            saveFromBox();
            return true;
        }

        // 预设行 / 删除
        for (int i = 0; i < presets.size(); i++) {
            int ry = rowY(i);
            if (mouseY >= listTop() && mouseY < listBottom()
                    && mouseX >= x && mouseX <= x + contentWidth && mouseY >= ry && mouseY <= ry + ROW_HEIGHT) {
                String name = presets.get(i);
                if (button == 0) {
                    if (hoverDelete(name, presets, mouseX, mouseY, x)) {
                        if (PresetManager.delete(name)) {
                            NotificationManager.info(Lang.get("预设", "Preset"), Lang.get("已删除: ", "Deleted: ") + name);
                        } else {
                            showFailure();
                        }
                    } else if (PresetManager.apply(name)) {
                        NotificationManager.success(Lang.get("预设", "Preset"), Lang.get("已切换: ", "Switched: ") + name);
                    } else {
                        showFailure();
                    }
                } else if (button == 1) {
                    if (PresetManager.delete(name)) {
                        NotificationManager.info(Lang.get("预设", "Preset"), Lang.get("已删除: ", "Deleted: ") + name);
                    } else {
                        showFailure();
                    }
                }
                return true;
            }
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void saveFromBox() {
        String name = nameBox != null ? nameBox.getValue().trim() : "";
        if (!PresetManager.isValidName(name)) {
            NotificationManager.warn(Lang.get("预设", "Preset"), Lang.get("名称无效（字母/数字/下划线/中文）", "Invalid name"));
            return;
        }
        if (PresetManager.save(name)) {
            NotificationManager.success(Lang.get("预设", "Preset"), Lang.get("已保存: ", "Saved: ") + name);
            nameBox.setValue("");
        } else {
            showFailure();
        }
    }

    private void showFailure() {
        NotificationManager.warn(Lang.get("预设", "Preset"),
                Lang.get("操作失败，请检查文件或查看日志", "Operation failed; check the file or logs"));
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            if (nameBox != null && nameBox.isFocused()) {
                saveFromBox();
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (mouseX < windowX || mouseX >= windowX + windowWidth || mouseY < listTop() || mouseY >= listBottom()) {
            return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
        }
        List<String> presets = PresetManager.list();
        int max = maxScroll(presets);
        if (max > 0) {
            scrollOffset = Mth.clamp(scrollOffset - (int) (verticalAmount * ROW_HEIGHT), 0, max);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public void renderBackground(GuiGraphics context, int mouseX, int mouseY, float delta) {
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(parent);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
