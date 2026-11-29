package mc.basalt.client.gui;

import java.awt.Color;
import java.util.List;
import mc.basalt.client.system.config.PresetManager;
import mc.basalt.client.ui.notifications.NotificationManager;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.utils.GuiUtil;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

public class PresetScreen extends Screen {
    private static final int WINDOW_BG = new Color(18, 18, 22, 245).getRGB();
    private static final int ROW_BG = new Color(30, 30, 36, 255).getRGB();
    private static final int ROW_BG_HOVER = new Color(42, 42, 50, 255).getRGB();
    private static final int ROW_HEIGHT = 24;
    private static final int CONTENT_WIDTH = 260;
    private final Screen parent;
    private final ThemeManager theme = ThemeManager.get();
    private int windowX;
    private int windowY;
    private int windowWidth = 330;
    private int windowHeight = 290;
    private int scrollOffset;
    private EditBox nameBox;

    public PresetScreen(Screen parent) {
        super(Component.literal(Lang.get("配置预设", "Config Presets")));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.windowWidth = Math.min(330, this.width - 10);
        this.windowHeight = Math.min(290, this.height - 10);
        this.windowX = (this.width - this.windowWidth) / 2;
        this.windowY = (this.height - this.windowHeight) / 2;
        this.scrollOffset = 0;
        this.clearWidgets();
        int x = this.windowX + (this.windowWidth - 260) / 2;
        int by = this.windowY + this.windowHeight - 34;
        this.nameBox = new EditBox(this.font, x, by, 168, 20, Component.literal(Lang.get("预设名", "Name")));
        this.nameBox.setMaxLength(32);
        this.nameBox.setHint(Component.literal(Lang.get("输入新预设名称...", "New preset name...")));
        this.addRenderableWidget(this.nameBox);
    }

    private int closeX() {
        return this.windowX + this.windowWidth - 22;
    }

    private int closeY() {
        return this.windowY + 8;
    }

    private int listTop() {
        return this.windowY + 42;
    }

    private int listBottom() {
        return this.windowY + this.windowHeight - 42;
    }

    private int rowY(int index) {
        return this.listTop() + 4 + index * 26 - this.scrollOffset;
    }

    private int maxScroll(List<String> presets) {
        int content = presets.size() * 26 + 4;
        int view = this.listBottom() - this.listTop();
        return Math.max(0, content - view);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, 0xB0000000);
        context.fill(this.windowX, this.windowY, this.windowX + this.windowWidth, this.windowY + this.windowHeight, WINDOW_BG);
        GuiUtil.border(context, this.windowX, this.windowY, this.windowWidth, this.windowHeight, this.theme.accent());
        context.text(this.font, this.title, this.windowX + 12, this.windowY + 12, 0xFFFFFFFF);
        context.fill(this.windowX, this.windowY + 28, this.windowX + this.windowWidth, this.windowY + 29, this.theme.accent());
        boolean hoverClose = mouseX >= this.closeX() && mouseX <= this.closeX() + 16 && mouseY >= this.closeY() && mouseY <= this.closeY() + 14;
        context.text(this.font, "✕", this.closeX() + 4, this.closeY() + 3, hoverClose ? 0xFFFF3232 : 0xFF909090);
        int x = this.windowX + (this.windowWidth - 260) / 2;
        List<String> presets = PresetManager.list();
        String active = PresetManager.getActivePreset();
        context.enableScissor(this.windowX + 2, this.listTop(), this.windowX + this.windowWidth - 2, this.listBottom());
        if (presets.isEmpty()) {
            context.centeredText(
                this.font,
                Lang.get("暂无预设 · 在下方输入名称保存当前配置", "No presets yet · Type a name below"),
                this.windowX + this.windowWidth / 2,
                this.listTop() + 20,
                0xFF7A7A7A
            );
        }

        for (int i = 0; i < presets.size(); i++) {
            int ry = this.rowY(i);
            String name = presets.get(i);
            boolean isActive = name.equals(active);
            boolean hover = mouseX >= x && mouseX <= x + 260 && mouseY >= ry && mouseY <= ry + 24;
            boolean hoverDelete = this.hoverDelete(name, presets, mouseX, mouseY, x);
            context.fill(x, ry, x + 260, ry + 24, hover ? ROW_BG_HOVER : ROW_BG);
            GuiUtil.border(context, x, ry, 260, 24, isActive ? this.theme.accent() : (hover ? 0xFF707078 : 0xFF6A6A6A));
            String label = isActive ? name + "  (当前)" : name;
            context.text(this.font, label, x + 8, ry + 8, isActive ? this.theme.accent() : 0xFFE0E0E0);
            int delX = x + 260 - 20;
            context.text(this.font, "✕", delX, ry + 8, hoverDelete ? 0xFFFF3232 : 0xFF707078);
        }

        context.disableScissor();
        int by = this.windowY + this.windowHeight - 34;
        boolean hoverSave = mouseX >= x + 260 - 86 && mouseX <= x + 260 && mouseY >= by && mouseY <= by + 20;
        context.fill(x + 260 - 86, by, x + 260, by + 20, hoverSave ? ROW_BG_HOVER : ROW_BG);
        GuiUtil.border(context, x + 260 - 86, by, 86, 20, hoverSave ? this.theme.accent() : 0xFF5A5A60);
        String save = Lang.get("保存为预设", "Save preset");
        context.text(this.font, save, x + 260 - 86 + (86 - this.font.width(save)) / 2, by + 6, 0xFFFFFFFF);
        super.extractRenderState(context, mouseX, mouseY, delta);
    }

    private boolean hoverDelete(String name, List<String> presets, double mouseX, double mouseY, int x) {
        int i = presets.indexOf(name);
        if (i < 0) {
            return false;
        }

        int ry = this.rowY(i);
        int delX = x + 260 - 20;
        return mouseX >= delX && mouseX <= delX + 12 && mouseY >= ry && mouseY <= ry + 24;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (event.button() == 0 && event.x() >= this.closeX() && event.x() <= this.closeX() + 16 && event.y() >= this.closeY() && event.y() <= this.closeY() + 14) {
            this.onClose();
            return true;
        }

        int x = this.windowX + (this.windowWidth - 260) / 2;
        List<String> presets = PresetManager.list();
        int by = this.windowY + this.windowHeight - 34;
        if (event.button() == 0 && event.x() >= x + 260 - 86 && event.x() <= x + 260 && event.y() >= by && event.y() <= by + 20) {
            this.saveFromBox();
            return true;
        }

        for (int i = 0; i < presets.size(); i++) {
            int ry = this.rowY(i);
            if (event.x() >= x && event.x() <= x + 260 && event.y() >= ry && event.y() <= ry + 24) {
                String name = presets.get(i);
                if (event.button() == 0) {
                    if (this.hoverDelete(name, presets, event.x(), event.y(), x)) {
                        if (PresetManager.delete(name)) {
                            NotificationManager.info(Lang.get("预设", "Preset"), Lang.get("已删除: ", "Deleted: ") + name);
                        }
                    } else if (PresetManager.apply(name)) {
                        NotificationManager.success(Lang.get("预设", "Preset"), Lang.get("已切换: ", "Switched: ") + name);
                    }
                } else if (event.button() == 1 && PresetManager.delete(name)) {
                    NotificationManager.info(Lang.get("预设", "Preset"), Lang.get("已删除: ", "Deleted: ") + name);
                }

                return true;
            }
        }

        return super.mouseClicked(event, doubled);
    }

    private void saveFromBox() {
        String name = this.nameBox != null ? this.nameBox.getValue().trim() : "";
        if (!PresetManager.isValidName(name)) {
            NotificationManager.warn(Lang.get("预设", "Preset"), Lang.get("名称无效（字母/数字/下划线/中文）", "Invalid name"));
        } else {
            if (PresetManager.save(name)) {
                NotificationManager.success(Lang.get("预设", "Preset"), Lang.get("已保存: ", "Saved: ") + name);
                this.nameBox.setValue("");
            }
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if ((event.keycode() == 40 || event.keycode() == 88) && this.nameBox != null && this.nameBox.isFocused()) {
            this.saveFromBox();
            return true;
        } else {
            return super.keyPressed(event);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        List<String> presets = PresetManager.list();
        int max = this.maxScroll(presets);
        if (max > 0) {
            this.scrollOffset = Mth.clamp(this.scrollOffset - (int) (scrollY * 24.0), 0, max);
            return true;
        } else {
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(this.parent);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
