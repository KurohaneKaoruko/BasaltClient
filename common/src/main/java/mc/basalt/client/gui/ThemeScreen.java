package mc.basalt.client.gui;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import mc.basalt.client.system.config.ConfigManager;
import mc.basalt.client.ui.notifications.NotificationManager;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.utils.GuiUtil;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * 主题设置界面：主色调取色器 + 预设色板 + 彩虹模式 + 列表样式 + HUD 背景设置。
 * 修改实时生效，退出自动保存。
 */
public class ThemeScreen extends Screen {
    private static final int WINDOW_BG = new Color(18, 18, 22, 245).getRGB();
    private static final int PANEL_BG = new Color(30, 30, 36, 255).getRGB();
    private static final int TEXT_DIM = 0xFF909090;

    private static final int[] PRESETS = {
            0xFFA060F0, 0xFF7C4DFF, 0xFF4D8CFF, 0xFF33C9A8, 0xFF5DD55D, 0xFFE8C33C,
            0xFFE8793C, 0xFFE85555, 0xFFE85FA8, 0xFF60CBE8, 0xFFB0B8C8, 0xFFF2F2F2
    };

    private static final int CONTENT_WIDTH = 250;
    private static final int SLIDER_H = 16;
    private static final int BTN_H = 18;
    private static final int ROW_GAP = 8;

    private final ThemeManager theme = ThemeManager.get();
    private final Screen parent;

    private final List<AbstractWidget> widgets = new ArrayList<>();
    private final List<Label> labels = new ArrayList<>();
    private final List<Integer> sectionDividers = new ArrayList<>();
    private int windowX;
    private int windowY;
    private int windowWidth = 310;
    private int windowHeight = 320;
    private int contentHeight;
    private int scrollOffset;
    private int rgbR;
    private int rgbG;
    private int rgbB;

    public ThemeScreen(Screen parent) {
        super(Component.literal(Lang.get("主题设置", "Theme Settings")));
        this.parent = parent;
    }

    @Override
    protected void init() {
        this.windowWidth = Math.min(310, this.width - 10);
        this.windowHeight = Math.min(320, this.height - 10);
        this.windowX = (this.width - this.windowWidth) / 2;
        this.windowY = (this.height - this.windowHeight) / 2;
        this.rebuild();
    }

    private void rebuild() {
        this.clearWidgets();
        this.widgets.clear();
        this.labels.clear();
        this.sectionDividers.clear();
        int x = this.windowX + (this.windowWidth - CONTENT_WIDTH) / 2;
        int y = this.windowY + 44;
        this.labels.add(new Label(Lang.get("主色调", "Accent color"), x, y, TEXT_DIM));
        y += 14;
        Color c = new Color(this.theme.getAccentColor());
        this.widgets.add(intSlider(x, y, CONTENT_WIDTH, SLIDER_H, Lang.get("红", "R"), c.getRed(), 0, 255, v -> this.setRgb(v, null, null)));
        y += 20;
        this.widgets.add(intSlider(x, y, CONTENT_WIDTH, SLIDER_H, Lang.get("绿", "G"), c.getGreen(), 0, 255, v -> this.setRgb(null, v, null)));
        y += 20;
        this.widgets.add(intSlider(x, y, CONTENT_WIDTH, SLIDER_H, Lang.get("蓝", "B"), c.getBlue(), 0, 255, v -> this.setRgb(null, null, v)));
        y += 24;
        int cols = 6;
        int cell = CONTENT_WIDTH / cols;

        for (int i = 0; i < PRESETS.length; i++) {
            this.widgets.add(new Swatch(x + i % cols * cell + 2, y + i / cols * 22, cell - 6, 18, PRESETS[i]));
        }

        y += (PRESETS.length + cols - 1) / cols * 22 + 6;
        this.sectionDividers.add(y);
        y += 8;
        this.labels.add(new Label(Lang.get("动态效果", "Effects"), x, y, TEXT_DIM));
        y += 14;
        this.widgets.add(new Toggle(x, y, CONTENT_WIDTH, BTN_H, Lang.get("彩虹模式", "Rainbow"), this.theme.isRainbow(), on -> {
            this.theme.setRainbow(on);
            this.rebuild();
        }));
        y += 22;
        this.widgets.add(floatSlider(x, y, CONTENT_WIDTH, SLIDER_H, Lang.get("循环速度", "Cycle speed"), this.theme.getRainbowSpeed(), 0.2F, 4.0F, 0.1F, this.theme::setRainbowSpeed));
        y += 24;
        this.sectionDividers.add(y);
        y += 8;
        this.labels.add(new Label(Lang.get("模块列表样式", "ArrayList style"), x, y, TEXT_DIM));
        y += 14;
        String[] modes = {Lang.get("主色", "Accent"), Lang.get("白色", "White"), Lang.get("彩虹", "Rainbow")};
        int third = 83;

        for (int i = 0; i < 3; i++) {
            int mode = i;
            this.widgets.add(new Toggle(x + i * third, y, third - 4, BTN_H, modes[i], this.theme.getListMode() == i, on -> {
                if (on) {
                    this.theme.setListMode(mode);
                }

                this.rebuild();
            }));
        }

        y += 26;
        this.sectionDividers.add(y);
        y += 8;
        this.labels.add(new Label("HUD", x, y, TEXT_DIM));
        y += 14;
        this.widgets.add(new Toggle(x, y, CONTENT_WIDTH, BTN_H, Lang.get("列表背景", "List background"), this.theme.isHudBackgroundEnabled(), this.theme::setHudBackgroundEnabled));
        y += 22;
        this.widgets.add(floatSlider(x, y, CONTENT_WIDTH, SLIDER_H, Lang.get("背景不透明度", "BG opacity"), this.theme.getHudBackgroundAlpha(), 0.0F, 1.0F, 0.05F, this.theme::setHudBackgroundAlpha));
        y += 26;
        this.contentHeight = y - (this.windowY + 44);

        for (AbstractWidget w : this.widgets) {
            this.addRenderableWidget(w);
        }

        this.clampScroll();
    }

    private Slider intSlider(int x, int y, int w, int h, String label, int value, int min, int max, IntConsumer setter) {
        return new Slider(x, y, w, h, label, value, min, max, setter);
    }

    private Slider floatSlider(int x, int y, int w, int h, String label, float value, float min, float max, float step, FloatSetter setter) {
        return new Slider(x, y, w, h, label, value, min, max, step, setter);
    }

    private void setRgb(Integer r, Integer g, Integer b) {
        Color c = new Color(this.theme.getAccentColor());
        this.rgbR = r != null ? r : c.getRed();
        this.rgbG = g != null ? g : c.getGreen();
        this.rgbB = b != null ? b : c.getBlue();
        this.theme.setAccentColor(new Color(this.rgbR, this.rgbG, this.rgbB).getRGB());
    }

    private void clampScroll() {
        int view = this.windowHeight - 44 - 40;
        int maxScroll = Math.max(0, this.contentHeight - view);
        this.scrollOffset = Mth.clamp(this.scrollOffset, 0, maxScroll);
        int top = this.windowY + 44;
        int bottom = this.windowY + this.windowHeight - 40;

        for (AbstractWidget w : this.widgets) {
            w.visible = w.getY() - this.scrollOffset >= top - 2 && w.getY() - this.scrollOffset + w.getHeight() <= bottom + 2;
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, 0xA0000000);
        context.fill(this.windowX, this.windowY, this.windowX + this.windowWidth, this.windowY + this.windowHeight, WINDOW_BG);
        GuiUtil.border(context, this.windowX, this.windowY, this.windowWidth, this.windowHeight, this.theme.accent());
        context.text(this.font, this.title, this.windowX + 12, this.windowY + 12, 0xFFFFFFFF);
        context.fill(this.windowX + this.windowWidth - 26, this.windowY + 8, this.windowX + this.windowWidth - 10, this.windowY + 22, this.theme.accentStatic());
        GuiUtil.border(context, this.windowX + this.windowWidth - 26, this.windowY + 8, 16, 14, 0xFFFFFFFF);
        context.fill(this.windowX, this.windowY + 28, this.windowX + this.windowWidth, this.windowY + 29, this.theme.accent());
        int clipTop = this.windowY + 34;
        int clipBottom = this.windowY + this.windowHeight - 38;

        for (Label label : this.labels) {
            int ly = label.y() - this.scrollOffset;
            if (ly >= clipTop && ly <= clipBottom) {
                context.text(this.font, label.text(), label.x(), ly, label.color());
            }
        }

        for (int divider : this.sectionDividers) {
            int dy = divider - this.scrollOffset;
            if (dy >= clipTop && dy <= clipBottom) {
                context.fill(this.windowX + 10, dy, this.windowX + this.windowWidth - 10, dy + 1, 0x40FFFFFF);
            }
        }

        for (AbstractWidget w : this.widgets) {
            int originalY = w.getY();
            w.setY(originalY - this.scrollOffset);
        }

        super.extractRenderState(context, mouseX, mouseY, delta);

        for (AbstractWidget w : this.widgets) {
            w.setY(w.getY() + this.scrollOffset);
        }

        int x = this.windowX + (this.windowWidth - CONTENT_WIDTH) / 2;
        int by = this.windowY + this.windowHeight - 30;
        boolean hover = mouseX >= x && mouseX <= x + CONTENT_WIDTH && mouseY >= by && mouseY <= by + 20;
        context.fill(x, by, x + CONTENT_WIDTH, by + 20, PANEL_BG);
        GuiUtil.border(context, x, by, CONTENT_WIDTH, 20, hover ? this.theme.accent() : 0xFFB0B0B8);
        String done = Lang.get("完成", "Done");
        context.text(this.font, done, x + (CONTENT_WIDTH - this.font.width(done)) / 2, by + 6, 0xFFFFFFFF);
        context.centeredText(this.font, Lang.get("修改实时生效 · 滚轮翻页 · ESC 退出并保存", "Live · Scroll · ESC to save"), this.width / 2, this.height - 12, 0xFF707070);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        int x = this.windowX + (this.windowWidth - CONTENT_WIDTH) / 2;
        int by = this.windowY + this.windowHeight - 30;
        if (event.button() == 0 && event.x() >= x && event.x() <= x + CONTENT_WIDTH && event.y() >= by && event.y() <= by + 20) {
            this.onClose();
            return true;
        }

        for (AbstractWidget w : this.widgets) {
            w.setY(w.getY() - this.scrollOffset);
        }

        boolean result = super.mouseClicked(event, doubled);

        for (AbstractWidget w : this.widgets) {
            w.setY(w.getY() + this.scrollOffset);
        }

        return result;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        for (AbstractWidget w : this.widgets) {
            w.setY(w.getY() - this.scrollOffset);
        }

        boolean result = super.mouseDragged(event, deltaX, deltaY);

        for (AbstractWidget w : this.widgets) {
            w.setY(w.getY() + this.scrollOffset);
        }

        return result;
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        for (AbstractWidget w : this.widgets) {
            w.setY(w.getY() - this.scrollOffset);
        }

        super.mouseMoved(mouseX, mouseY);

        for (AbstractWidget w : this.widgets) {
            w.setY(w.getY() + this.scrollOffset);
        }
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        for (AbstractWidget w : this.widgets) {
            w.setY(w.getY() - this.scrollOffset);
        }

        boolean result = super.mouseReleased(event);

        for (AbstractWidget w : this.widgets) {
            w.setY(w.getY() + this.scrollOffset);
        }

        return result;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int view = this.windowHeight - 44 - 40;
        int maxScroll = Math.max(0, this.contentHeight - view);
        if (maxScroll > 0) {
            this.scrollOffset = Mth.clamp(this.scrollOffset - (int) (scrollY * 20.0), 0, maxScroll);
            this.clampScroll();
            return true;
        } else {
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }
    }

    @Override
    public void onClose() {
        ConfigManager.save();
        NotificationManager.success("主题", "设置已保存");
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(this.parent);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @FunctionalInterface
    interface FloatSetter {
        void accept(float value);
    }

    private record Label(String text, int x, int y, int color) {
    }

    private class Slider extends AbstractWidget {
        private final String label;
        private final IntConsumer intSetter;
        private final FloatSetter floatSetter;
        private final int intMin;
        private final int intMax;
        private final float floatMin;
        private final float floatMax;
        private final float floatStep;
        private boolean dragging;
        private int intValue;
        private float floatValue;

        Slider(int x, int y, int width, int height, String label, int value, int min, int max, IntConsumer setter) {
            super(x, y, width, height, Component.empty());
            this.label = label;
            this.intSetter = setter;
            this.floatSetter = null;
            this.intMin = min;
            this.intMax = max;
            this.floatMin = 0.0F;
            this.floatMax = 1.0F;
            this.floatStep = 0.05F;
            this.intValue = value;
        }

        Slider(int x, int y, int width, int height, String label, float value, float min, float max, float step, FloatSetter setter) {
            super(x, y, width, height, Component.empty());
            this.label = label;
            this.intSetter = null;
            this.floatSetter = setter;
            this.intMin = 0;
            this.intMax = 255;
            this.floatMin = min;
            this.floatMax = max;
            this.floatStep = step;
            this.floatValue = value;
        }

        private String display() {
            return this.intSetter != null ? this.label + ": " + this.intValue : this.label + ": " + String.format(Locale.ROOT, "%.2f", this.floatValue);
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
            context.fill(this.getX(), this.getY(), this.getX() + this.width, this.getY() + this.height, PANEL_BG);
            double percent = this.intSetter != null
                    ? (double) (this.intValue - this.intMin) / (this.intMax - this.intMin)
                    : (double) (this.floatValue - this.floatMin) / (this.floatMax - this.floatMin);
            int fill = (int) (this.width * Mth.clamp(percent, 0.0, 1.0));
            context.fill(this.getX(), this.getY(), this.getX() + fill, this.getY() + this.height, theme.accent());
            GuiUtil.border(context, this.getX(), this.getY(), this.width, this.height, !this.isHovered() && !this.dragging ? 0xFFB0B0B8 : 0xFFFFFFFF);
            String text = this.display();
            int tw = font.width(text);
            context.text(font, text, this.getX() + (this.width - tw) / 2, this.getY() + 4, 0xFFFFFFFF);
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubled) {
            this.dragging = true;
            this.apply(event.x());
        }

        @Override
        public void onRelease(MouseButtonEvent event) {
            this.dragging = false;
        }

        @Override
        protected void onDrag(MouseButtonEvent event, double deltaX, double deltaY) {
            if (this.dragging) {
                this.apply(event.x());
            }
        }

        private void apply(double mouseX) {
            double percent = Mth.clamp((mouseX - this.getX()) / this.width, 0.0, 1.0);
            if (this.intSetter != null) {
                int v = (int) Math.round(this.intMin + percent * (this.intMax - this.intMin));
                if (v != this.intValue) {
                    this.intValue = v;
                    this.intSetter.accept(v);
                }
            } else {
                float v = this.floatMin + (float) percent * (this.floatMax - this.floatMin);
                v = Math.round(v / this.floatStep) * this.floatStep;
                this.floatValue = v;
                this.floatSetter.accept(v);
            }
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput builder) {
        }
    }

    private class Swatch extends AbstractWidget {
        private final int color;

        Swatch(int x, int y, int width, int height, int color) {
            super(x, y, width, height, Component.empty());
            this.color = color;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
            context.fill(this.getX(), this.getY(), this.getX() + this.width, this.getY() + this.height, this.color);
            boolean selected = theme.getAccentColor() == this.color;
            GuiUtil.border(context, this.getX(), this.getY(), this.width, this.height, !selected && !this.isHovered() ? 0x50000000 : 0xFFFFFFFF);
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubled) {
            theme.setAccentColor(this.color);
            rebuild();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput builder) {
        }
    }

    private class Toggle extends AbstractWidget {
        private final Consumer<Boolean> onToggle;
        private boolean state;

        Toggle(int x, int y, int width, int height, String label, boolean on, Consumer<Boolean> onToggle) {
            super(x, y, width, height, Component.literal(label));
            this.onToggle = onToggle;
            this.state = on;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
            context.fill(this.getX(), this.getY(), this.getX() + this.width, this.getY() + this.height, PANEL_BG);
            GuiUtil.border(context, this.getX(), this.getY(), this.width, this.height, this.state ? theme.accent() : 0xFFB0B0B8);
            String text = this.getMessage().getString() + (this.state ? ": 开" : ": 关");
            int tw = font.width(text);
            context.text(font, text, this.getX() + (this.width - tw) / 2, this.getY() + 5, this.state ? 0xFFFFFFFF : 0xFFB0B0B8);
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubled) {
            this.state = !this.state;
            this.onToggle.accept(this.state);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput builder) {
        }
    }
}
