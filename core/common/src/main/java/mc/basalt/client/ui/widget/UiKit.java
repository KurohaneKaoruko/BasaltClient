package mc.basalt.client.ui.widget;

import mc.basalt.client.accessor.FontAccessor;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.utils.GuiUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 统一视觉语言的控件库（所有设置类界面共用，保证一致性）。
 * Shared rectangular controls and typography for the ClickGUI settings surfaces.
 */
public final class UiKit {
    public static final ResourceLocation UI_FONT = ResourceLocation.fromNamespaceAndPath(
            "basalt-client", "ui");
    public static final int UI_LINE_HEIGHT = 12;
    public static final int TEXT_Y_OFFSET = 1;

    private static Font sourceFont;
    private static Font uiFont;

    private UiKit() {
    }

    /** 统一配色。 */
    public static final int BG_WINDOW = 0xE908080B;
    public static final int BG_PANEL = 0xA6060608;
    public static final int BG_PANEL_HOVER = 0xD91A111F;
    public static final int BORDER = 0x66544760;
    public static final int TEXT = 0xFFF0EBF4;
    public static final int TEXT_DIM = 0xFFB7AFBD;
    public static final int BTN_HEIGHT = 20;

    /** 绘制标准面板底。 */
    public static void panel(GuiGraphics g, int x, int y, int w, int h, boolean hover) {
        g.fill(x, y, x + w, y + h, hover ? BG_PANEL_HOVER : BG_PANEL);
        GuiUtil.border(g, x, y, w, h, hover ? ThemeManager.get().accent() : BORDER);
    }

    /** 居中文字。 */
    public static void centerText(GuiGraphics g, String text, int x, int y, int w, int color) {
        drawText(g, text, x + (w - textWidth(text)) / 2, y, color);
    }

    /**
     * UI font view backed by the live native font-set resolver.
     * Plain/default-style text resolves to the Basalt UI font while explicit
     * font styles continue to resolve through Minecraft's current font map.
     */
    public static Font font() {
        Font currentSource = Minecraft.getInstance().font;
        if (currentSource != sourceFont) {
            FontAccessor accessor = (FontAccessor) (Object) currentSource;
            uiFont = new Font(fontId -> accessor.basalt$getFontSet(
                    Style.DEFAULT_FONT.equals(fontId) ? UI_FONT : fontId),
                    accessor.basalt$filterFishyGlyphs());
            sourceFont = currentSource;
        }
        return uiFont;
    }

    public static Component styled(String text) {
        return Component.literal(text).setStyle(Style.EMPTY.withFont(UI_FONT));
    }

    public static Component styled(Component text) {
        return text.copy().setStyle(text.getStyle().withFont(UI_FONT));
    }

    public static int textWidth(String text) {
        return font().width(styled(text));
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    public static String fitText(String text, int maxWidth) {
        if (maxWidth <= 0 || text.isEmpty()) {
            return "";
        }
        if (textWidth("…") > maxWidth) {
            return "";
        }
        if (textWidth(text) <= maxWidth) {
            return text;
        }
        StringBuilder result = new StringBuilder();
        int length = text.length();
        for (int offset = 0; offset < length;) {
            int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (textWidth(result.toString() + new String(Character.toChars(codePoint)) + "…") > maxWidth) {
                break;
            }
            result.appendCodePoint(codePoint);
        }
        return result + "…";
    }

    public static void drawText(GuiGraphics graphics, String text, int x, int y, int color) {
        graphics.drawString(font(), styled(text), x, y + TEXT_Y_OFFSET, color, false);
    }

    public static void drawText(GuiGraphics graphics, Component text, int x, int y, int color) {
        graphics.drawString(font(), styled(text), x, y + TEXT_Y_OFFSET, color, false);
    }

    public static void drawCenteredText(GuiGraphics graphics, String text, int centerX, int y, int color) {
        drawText(graphics, text, centerX - textWidth(text) / 2, y, color);
    }

    /**
     * 操作按钮：labelSupplier 每帧取文案（可反映实时状态），
     * selectedSupplier 非空时以主题色高亮表示"选中"。
     */
    public static class ActionButton extends AbstractWidget {
        private final Supplier<String> label;
        private final Runnable onPress;
        private final Supplier<Boolean> selected;

        public ActionButton(int x, int y, int w, int h, Supplier<String> label, Runnable onPress) {
            this(x, y, w, h, label, onPress, null);
        }

        public ActionButton(int x, int y, int w, int h, Supplier<String> label, Runnable onPress, Supplier<Boolean> selected) {
            super(x, y, w, h, Component.empty());
            this.label = label;
            this.onPress = onPress;
            this.selected = selected;
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
            boolean sel = selected != null && selected.get();
            g.fill(getX(), getY(), getX() + this.width, getY() + this.height,
                    isHovered() || sel ? BG_PANEL_HOVER : BG_PANEL);
            g.fill(getX(), getY() + this.height - 1, getX() + this.width,
                    getY() + this.height, withAlpha(BORDER, isHovered() || sel ? 180 : 95));
            if (isHovered() || sel) {
                g.fill(getX(), getY(), getX() + 2, getY() + this.height,
                        ThemeManager.get().accent());
            }
            drawText(g, fitText(label.get(), this.width - 24), getX() + 12,
                    getY() + (this.height - UI_LINE_HEIGHT) / 2,
                    sel || isHovered() ? TEXT : TEXT_DIM);
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            onPress.run();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput builder) {
        }
    }

    /**
     * 开关按钮：内部维护布尔状态。
     */
    public static class ToggleButton extends AbstractWidget {
        private final Supplier<String> label;
        private final java.util.function.BooleanSupplier stateGetter;
        private final java.util.function.Consumer<Boolean> onChange;

        public ToggleButton(int x, int y, int w, int h, Supplier<String> label,
                java.util.function.BooleanSupplier stateGetter, java.util.function.Consumer<Boolean> onChange) {
            super(x, y, w, h, Component.empty());
            this.label = label;
            this.stateGetter = stateGetter;
            this.onChange = onChange;
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
            boolean state = stateGetter.getAsBoolean();
            g.fill(getX(), getY(), getX() + this.width, getY() + this.height,
                    isHovered() ? BG_PANEL_HOVER : BG_PANEL);
            g.fill(getX(), getY() + this.height - 1, getX() + this.width,
                    getY() + this.height, withAlpha(BORDER, isHovered() ? 180 : 95));
            String onText = mc.basalt.client.ui.theme.Lang.get("开", "ON");
            String offText = mc.basalt.client.ui.theme.Lang.get("关", "OFF");
            String value = state ? onText : offText;
            int chipWidth = textWidth(value) + 12;
            int chipX = getX() + this.width - 10 - chipWidth;
            int chipY = getY() + 4;
            if (state) {
                g.fill(getX() + 3, getY() + 5, getX() + 5, getY() + this.height - 5,
                        ThemeManager.get().accent());
            }
            g.fill(chipX, chipY, chipX + chipWidth, chipY + this.height - 8,
                    withAlpha(ThemeManager.get().accent(), state ? 36 : 18));
            GuiUtil.border(g, chipX, chipY, chipWidth, this.height - 8,
                    state ? withAlpha(ThemeManager.get().accent(), 180) : BORDER);
            int textY = getY() + (this.height - UI_LINE_HEIGHT) / 2;
            drawCenteredText(g, value, chipX + chipWidth / 2, textY,
                    state ? ThemeManager.get().accent() : TEXT_DIM);
            drawText(g, fitText(label.get(), Math.max(1, chipX - getX() - 22)),
                    getX() + 12, textY, TEXT_DIM);
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            onChange.accept(!stateGetter.getAsBoolean());
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput builder) {
        }
    }

    /**
     * 浮点滑条：accent 填充 + 居中数值。
     */
    public static class Slider extends AbstractWidget {
        private final Supplier<String> label;
        private final java.util.function.DoubleSupplier valueGetter;
        private final java.util.function.DoubleConsumer valueSetter;
        private final double min;
        private final double max;
        private boolean dragging;

        public Slider(int x, int y, int w, int h, Supplier<String> label,
                double min, double max, java.util.function.DoubleSupplier valueGetter, java.util.function.DoubleConsumer valueSetter) {
            super(x, y, w, h, Component.empty());
            this.label = label;
            this.min = min;
            this.max = max;
            this.valueGetter = valueGetter;
            this.valueSetter = valueSetter;
        }

        private double value() {
            return Mth.clamp(valueGetter.getAsDouble(), min, max);
        }

        private String valueText() {
            double v = value();
            return v == Math.floor(v) && Math.abs(v) < 1000
                    ? String.valueOf((long) v)
                    : String.format(java.util.Locale.ROOT, "%.2f", v);
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
            g.fill(getX(), getY(), getX() + this.width, getY() + this.height,
                    isHovered() || dragging ? BG_PANEL_HOVER : BG_PANEL);
            double percent = (value() - min) / (max - min);
            int fill = (int) (this.width * Mth.clamp(percent, 0, 1));
            g.fill(getX(), getY() + this.height - 2, getX() + this.width, getY() + this.height - 1, BORDER);
            g.fill(getX(), getY() + this.height - 2, getX() + fill, getY() + this.height - 1, ThemeManager.get().accent());
            if (isHovered() || dragging) {
                GuiUtil.border(g, getX(), getY(), this.width, this.height, ThemeManager.get().accent());
            }
            String value = valueText();
            int textY = getY() + (this.height - UI_LINE_HEIGHT) / 2;
            drawText(g, fitText(label.get(), Math.max(1, this.width - textWidth(value) - 30)),
                    getX() + 10, textY, TEXT_DIM);
            drawText(g, value, getX() + this.width - textWidth(value) - 10, textY, TEXT);
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            dragging = true;
            apply(mouseX);
        }

        @Override
        public void onDrag(double mouseX, double mouseY, double deltaX, double deltaY) {
            if (dragging) {
                apply(mouseX);
            }
        }

        @Override
        public void onRelease(double mouseX, double mouseY) {
            dragging = false;
        }

        private void apply(double mouseX) {
            double percent = Mth.clamp((mouseX - getX()) / (double) this.width, 0, 1);
            valueSetter.accept(min + percent * (max - min));
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput builder) {
        }
    }

    /**
     * 色块按钮（预设色板用）：纯色填充 + 选中/悬停白边。
     */
    public static class Swatch extends AbstractWidget {
        private final int color;
        private final Supplier<Boolean> selected;
        private final Runnable onSelect;

        public Swatch(int x, int y, int w, int h, int color, Supplier<Boolean> selected, Runnable onSelect) {
            super(x, y, w, h, Component.empty());
            this.color = color;
            this.selected = selected;
            this.onSelect = onSelect;
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
            g.fill(getX(), getY(), getX() + this.width, getY() + this.height, color);
            GuiUtil.border(g, getX(), getY(), this.width, this.height,
                    selected.get() ? ThemeManager.get().accent() : isHovered() ? 0xFFE8EDF5 : 0x70424E60);
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            onSelect.run();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput builder) {
        }
    }
}
