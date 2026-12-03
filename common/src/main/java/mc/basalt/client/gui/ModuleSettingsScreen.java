package mc.basalt.client.gui;

import mc.basalt.client.event.events.MouseEvent;
import mc.basalt.client.system.config.ConfigManager;
import mc.basalt.client.system.config.MacroManager;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.movement.Scaffold;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.KeybindSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.system.settings.Setting;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.ui.widget.UiKit;
import mc.basalt.client.utils.GuiUtil;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 固定标题和底部操作；设置在独立的可滚动区域中显示。 */
public class ModuleSettingsScreen extends Screen {
    private static final int ROW_HEIGHT = 21;
    private static final int GAP = 5;
    private static final int PADDING = 16;

    private final Module module;
    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();
    private final List<AbstractWidget> footer = new ArrayList<>();
    private final List<BindingRow> bindingRows = new ArrayList<>();
    private final boolean startBinding;
    private List<FormattedCharSequence> description = List.of();
    private boolean initialized;
    private boolean waitingForBind;
    private String bindingError;
    private KeybindSetting waitingForSetting;
    private Button bindButton;
    private int windowX, windowY, windowWidth, windowHeight;
    private int bodyTop, bodyBottom, contentHeight, scrollOffset;

    private record Row(AbstractWidget widget, int offset) {
    }

    private record BindingRow(KeybindSetting setting, Button button) {
    }

    public ModuleSettingsScreen(Module module, Screen parent) {
        this(module, parent, false);
    }

    public ModuleSettingsScreen(Module module, Screen parent, boolean startBinding) {
        super(Component.literal(Lang.moduleDisplayName(module)));
        this.module = module;
        this.parent = parent;
        this.startBinding = startBinding;
    }

    @Override
    protected void init() {
        cancelBinding();
        setFocused(null);
        clearWidgets();
        rows.clear();
        footer.clear();
        bindingRows.clear();
        windowWidth = Math.min(520, width - 32);
        int contentWidth = windowWidth - PADDING * 2;
        description = font.split(UiKit.styled(Lang.moduleDescription(module)), contentWidth);
        int columns = contentWidth >= 300 ? 2 : 1;
        int bodyTopOffset = 42 + Math.min(2, description.size()) * UiKit.UI_LINE_HEIGHT + 10;
        if (module instanceof Scaffold) {
            bodyTopOffset += 14;
        }
        int maxWindowHeight = Math.min(390, height - 24);
        windowHeight = Math.min(maxWindowHeight, bodyTopOffset + preferredContentHeight(columns) + 42);
        windowX = (width - windowWidth) / 2;
        windowY = (height - windowHeight) / 2;
        bodyTop = windowY + bodyTopOffset;
        bodyBottom = windowY + windowHeight - 42;

        int columnWidth = (contentWidth - (columns - 1) * GAP) / columns;
        int offset = 0;
        int column = 0;
        addRow(button(windowX + PADDING, bodyTop, columnWidth, stateLabel(), button -> {
            module.toggle();
                button.setMessage(stateLabel());
            }), offset);
        if (columns == 1) {
            offset += ROW_HEIGHT + GAP;
        }
        bindButton = button(windowX + PADDING + (columns - 1) * (columnWidth + GAP), bodyTop + offset,
                columnWidth, Component.empty(), button -> {
                    waitingForSetting = null;
                    bindingError = null;
                    waitingForBind = !waitingForBind;
                    updateBindLabel();
                });
        addRow(bindButton, offset);
        offset += ROW_HEIGHT + GAP;

        for (Setting<?> setting : module.getSettings()) {
            if (!setting.isVisible()) {
                continue;
            }
            if (setting instanceof DoubleSetting number) {
                if (column != 0) {
                    offset += ROW_HEIGHT + GAP;
                    column = 0;
                }
                addRow(new SettingSlider(windowX + PADDING, bodyTop + offset, contentWidth, number), offset);
                offset += ROW_HEIGHT + GAP;
                continue;
            }
            int x = windowX + PADDING + column * (columnWidth + GAP);
            if (setting instanceof BooleanSetting bool) {
                addRow(button(x, bodyTop + offset, columnWidth, Component.literal(bool.getName() + ": "
                        + (bool.get() ? Lang.get("开", "ON") : Lang.get("关", "OFF"))), button -> {
                    bool.toggle();
                    init();
                }), offset);
            } else if (setting instanceof ModeSetting mode) {
                addRow(button(x, bodyTop + offset, columnWidth, Component.literal(mode.getName() + ": " + mode.get()), button -> {
                    mode.cycle();
                    init();
                }), offset);
            } else if (setting instanceof KeybindSetting keybind) {
                Button binding = button(x, bodyTop + offset, columnWidth, Component.empty(), button -> {
                    waitingForBind = false;
                    waitingForSetting = waitingForSetting == keybind ? null : keybind;
                    updateBindLabel();
                });
                bindingRows.add(new BindingRow(keybind, binding));
                addRow(binding, offset);
            }
            column = (column + 1) % columns;
            if (column == 0) {
                offset += ROW_HEIGHT + GAP;
            }
        }
        contentHeight = offset + (column == 0 ? 0 : ROW_HEIGHT + GAP);
        int footerWidth = (contentWidth - GAP) / 2;
        addFooter(button(windowX + PADDING, windowY + windowHeight - 30, footerWidth,
                Component.literal(Lang.get("恢复默认设置", "Reset settings")), button -> {
                    module.getSettings().forEach(Setting::reset);
                    init();
                }));
        addFooter(button(windowX + PADDING + footerWidth + GAP, windowY + windowHeight - 30, footerWidth,
                Component.literal(Lang.get("返回", "Back")), button -> onClose()));
        if (!initialized) {
            waitingForBind = startBinding;
            initialized = true;
        }
        updateBindLabel();
        updateScroll();
    }

    private int preferredContentHeight(int columns) {
        int stride = ROW_HEIGHT + GAP;
        int offset = columns == 1 ? stride : 0;
        int column = 0;
        offset += stride;

        for (Setting<?> setting : module.getSettings()) {
            if (!setting.isVisible()) {
                continue;
            }
            if (setting instanceof DoubleSetting) {
                if (column != 0) {
                    offset += stride;
                    column = 0;
                }
                offset += stride;
                continue;
            }
            column = (column + 1) % columns;
            if (column == 0) {
                offset += stride;
            }
        }
        return offset + (column == 0 ? 0 : stride);
    }

    private Component stateLabel() {
        return Component.literal(module.isEnabled() ? Lang.get("状态：开启", "State: ON") : Lang.get("状态：关闭", "State: OFF"));
    }

    private void addRow(AbstractWidget widget, int offset) {
        rows.add(new Row(widget, offset));
        addWidget(widget);
    }

    private void addFooter(AbstractWidget widget) {
        footer.add(widget);
        addRenderableWidget(widget);
    }

    private int maxScroll() {
        return Math.max(0, contentHeight - (bodyBottom - bodyTop));
    }

    private void updateScroll() {
        scrollOffset = Mth.clamp(scrollOffset, 0, maxScroll());
        for (Row row : rows) {
            int y = bodyTop + row.offset - scrollOffset;
            row.widget.setY(y);
        }
    }

    @Override
    public void setFocused(GuiEventListener listener) {
        if (listener != null && !children().contains(listener)) {
            listener = null;
        }
        super.setFocused(listener);
        for (Row row : rows) {
            if (row.widget != listener) {
                continue;
            }
            if (row.widget.getY() < bodyTop) {
                scrollOffset = row.offset;
            } else if (row.widget.getY() + ROW_HEIGHT > bodyBottom) {
                scrollOffset = row.offset + ROW_HEIGHT - (bodyBottom - bodyTop);
            }
            updateScroll();
            break;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        int backdropAlpha = Math.round(ThemeManager.get().getClickGuiBackdropAlpha() * 255);
        graphics.fill(0, 0, width, height, backdropAlpha << 24);
        graphics.fill(windowX, windowY, windowX + windowWidth, windowY + windowHeight, UiKit.BG_WINDOW);
        GuiUtil.border(graphics, windowX, windowY, windowWidth, windowHeight, UiKit.BORDER);
        graphics.fill(windowX, windowY, windowX + 4, windowY + 32, accent());
        UiKit.drawText(graphics, Lang.moduleDisplayName(module), windowX + PADDING, windowY + 14, UiKit.TEXT);
        graphics.fill(windowX + PADDING, windowY + 34, windowX + windowWidth - PADDING,
                windowY + 35, 0x70443A50);
        int y = windowY + 42;
        for (FormattedCharSequence line : description.stream().limit(2).toList()) {
            graphics.drawString(font, line, windowX + PADDING, y + UiKit.TEXT_Y_OFFSET, UiKit.TEXT_DIM);
            y += UiKit.UI_LINE_HEIGHT;
        }
        if (module instanceof Scaffold scaffold) {
            UiKit.drawText(graphics, Lang.get("铺路状态：", "Scaffold: ") + scaffold.getStatus(),
                    windowX + PADDING, bodyTop - 14, accent());
        }
        graphics.fill(windowX + PADDING, bodyTop - 7, windowX + windowWidth - PADDING,
                bodyTop - 6, UiKit.BORDER);
        graphics.enableScissor(windowX + 1, bodyTop, windowX + windowWidth - 1, bodyBottom);
        for (Row row : rows) {
            if (row.widget.getY() + ROW_HEIGHT > bodyTop && row.widget.getY() < bodyBottom) {
                row.widget.render(graphics, mouseX, mouseY >= bodyTop && mouseY < bodyBottom ? mouseY : -1, delta);
            }
        }
        graphics.disableScissor();
        if (maxScroll() > 0) {
            int viewport = bodyBottom - bodyTop;
            int thumb = Math.max(16, viewport * viewport / contentHeight);
            int thumbY = bodyTop + (viewport - thumb) * scrollOffset / maxScroll();
            graphics.fill(windowX + windowWidth - 6, bodyTop, windowX + windowWidth - 4, bodyBottom, 0xFF303744);
            graphics.fill(windowX + windowWidth - 6, thumbY, windowX + windowWidth - 4, thumbY + thumb, accent());
        }
        super.render(graphics, mouseX, mouseY, delta);
        if (bindingError != null) {
            UiKit.drawCenteredText(graphics, bindingError, width / 2, windowY + windowHeight - 47, 0xFFFFB36B);
        }
        if (waitingForBind) {
            graphics.renderTooltip(font, UiKit.styled(Lang.get("按键或鼠标绑定；ESC / Delete 清除", "Press a key or mouse button; ESC / Delete clears")), mouseX, mouseY);
        } else if (waitingForSetting != null) {
            graphics.renderTooltip(font, UiKit.styled(Lang.get("按键盘按键绑定；ESC / Delete 清除", "Press a keyboard key; ESC / Delete clears")), mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (waitingForBind && button >= 0 && button <= GLFW.GLFW_MOUSE_BUTTON_LAST) {
            captureModuleBind(MouseEvent.encode(button));
            waitingForBind = false;
            updateBindLabel();
            return true;
        }
        if (y >= bodyTop && y < bodyBottom) {
            return super.mouseClicked(x, y, button);
        }
        for (AbstractWidget widget : footer) {
            if (widget.mouseClicked(x, y, button)) {
                setFocused(widget);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (x >= windowX && x < windowX + windowWidth && y >= bodyTop && y < bodyBottom) {
            scrollOffset -= (int) (vertical * (ROW_HEIGHT + GAP));
            updateScroll();
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (waitingForSetting != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_DELETE) {
                waitingForSetting.set(KeybindSetting.NONE);
                cancelBinding();
            } else if (key != KeybindSetting.NONE && KeybindSetting.isValidKey(key)) {
                waitingForSetting.set(key);
                cancelBinding();
            }
            updateBindLabel();
            return true;
        }
        if (waitingForBind) {
            if (key != GLFW.GLFW_KEY_UNKNOWN) {
                captureModuleBind(key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_DELETE ? -1 : key);
                waitingForBind = false;
                updateBindLabel();
            }
            return true;
        }
        if (key == GLFW.GLFW_KEY_PAGE_UP || key == GLFW.GLFW_KEY_PAGE_DOWN) {
            scrollOffset += (key == GLFW.GLFW_KEY_PAGE_DOWN ? 1 : -1) * (bodyBottom - bodyTop);
            updateScroll();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    private void updateBindLabel() {
        bindButton.setMessage(Component.literal(waitingForBind ? Lang.get("等待按键或鼠标…", "Press key or mouse…")
                : Lang.get("绑定：", "Bind: ") + module.getKeyName()));
        for (BindingRow row : bindingRows) {
            row.button.setMessage(Component.literal(row.setting.getName() + ": "
                    + (waitingForSetting == row.setting ? Lang.get("等待按键…", "Press a key…") : row.setting.getKeyName())));
        }
    }

    private void captureModuleBind(int key) {
        boolean rejected = key >= 0 && module.getKey() != key && MacroManager.get().isKeyBound(key);
        module.setKey(key);
        bindingError = rejected
                ? Lang.get("该输入已绑定宏，模块按键未更改", "That input is assigned to a macro; module bind unchanged")
                : null;
    }

    public boolean isCapturingBinding() {
        return waitingForBind || waitingForSetting != null;
    }

    private void cancelBinding() {
        waitingForBind = false;
        waitingForSetting = null;
    }

    private static int accent() {
        return ThemeManager.get().accent();
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) { }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { cancelBinding(); if (minecraft != null) minecraft.setScreen(parent); }
    @Override public void removed() { cancelBinding(); ConfigManager.save(); super.removed(); }

    private Button button(int x, int y, int width, Component message, Button.OnPress action) {
        return new SettingsButton(x, y, width, message, action);
    }

    private final class SettingsButton extends Button {
        SettingsButton(int x, int y, int width, Component message, Button.OnPress action) {
            super(x, y, width, ROW_HEIGHT, message, action, DEFAULT_NARRATION);
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
            boolean hover = isHoveredOrFocused();
            graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), hover ? UiKit.BG_PANEL_HOVER : UiKit.BG_PANEL);
            GuiUtil.border(graphics, getX(), getY(), getWidth(), getHeight(),
                    hover ? withAlpha(accent(), 210) : 0x88544760);
            if (hover) {
                graphics.fill(getX(), getY(), getX() + 2, getY() + getHeight(), accent());
            }
            String text = getMessage().getString();
            int separator = text.indexOf('：');
            int separatorLength = 1;
            int asciiSeparator = text.indexOf(": ");
            if (separator < 0 || asciiSeparator >= 0 && asciiSeparator < separator) {
                separator = asciiSeparator;
                separatorLength = 2;
            }
            int textY = getY() + (getHeight() - UiKit.UI_LINE_HEIGHT) / 2;
            if (separator < 0) {
                String label = UiKit.fitText(text, Math.max(1, getWidth() - 20));
                UiKit.drawCenteredText(graphics, label, getX() + getWidth() / 2, textY, UiKit.TEXT);
                return;
            }

            int labelX = getX() + 12;
            String label = text.substring(0, separator).strip();
            String value = text.substring(separator + separatorLength).strip();
            boolean enabled = value.equals("开") || value.equalsIgnoreCase("ON");
            boolean disabled = value.equals("关") || value.equalsIgnoreCase("OFF");
            if (enabled || disabled) {
                String status = UiKit.fitText(value, Math.max(1, getWidth() / 2 - 24));
                int statusWidth = UiKit.textWidth(status) + 12;
                int statusX = getX() + getWidth() - 12 - statusWidth;
                int statusY = getY() + 4;
                graphics.fill(statusX, statusY, statusX + statusWidth, statusY + getHeight() - 8,
                        withAlpha(accent(), enabled ? 36 : 18));
                GuiUtil.border(graphics, statusX, statusY, statusWidth, getHeight() - 8,
                        enabled ? withAlpha(accent(), 180) : UiKit.BORDER);
                UiKit.drawCenteredText(graphics, status, statusX + statusWidth / 2, textY,
                        enabled ? accent() : UiKit.TEXT_DIM);
                label = UiKit.fitText(label, Math.max(1, statusX - labelX - 10));
            } else {
                value = UiKit.fitText(value, Math.max(1, getWidth() / 2 - 24));
                int valueX = getX() + getWidth() - 12 - UiKit.textWidth(value);
                label = UiKit.fitText(label, Math.max(1, valueX - labelX - 10));
                UiKit.drawText(graphics, value, valueX, textY, UiKit.TEXT);
            }
            UiKit.drawText(graphics, label, labelX, textY, UiKit.TEXT_DIM);
        }
    }

    private final class SettingSlider extends AbstractWidget {
        private final DoubleSetting setting;

        SettingSlider(int x, int y, int width, DoubleSetting setting) {
            super(x, y, width, ROW_HEIGHT, Component.literal(setting.getName()));
            this.setting = setting;
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
            double range = setting.getMax() - setting.getMin();
            double progress = range <= 0 ? 0 : (setting.get() - setting.getMin()) / range;
            graphics.fill(getX(), getY(), getX() + width, getY() + height,
                    isHoveredOrFocused() ? UiKit.BG_PANEL_HOVER : UiKit.BG_PANEL);
            graphics.fill(getX(), getY() + height - 2, getX() + width, getY() + height - 1,
                    0x55443A50);
            graphics.fill(getX(), getY() + height - 2, getX() + (int) (width * progress), getY() + height, accent());
            if (isHoveredOrFocused()) {
                GuiUtil.border(graphics, getX(), getY(), width, height, accent());
            }
            String value = BigDecimal.valueOf(setting.get()).stripTrailingZeros().toPlainString();
            UiKit.drawText(graphics, setting.getName(), getX() + 9,
                    getY() + (height - UiKit.UI_LINE_HEIGHT) / 2 - 1, UiKit.TEXT_DIM);
            UiKit.drawText(graphics, value, getX() + width - UiKit.textWidth(value) - 9,
                    getY() + (height - UiKit.UI_LINE_HEIGHT) / 2 - 1, UiKit.TEXT);
        }

        @Override public void onClick(double x, double y) { apply(x); }
        @Override public void onDrag(double x, double y, double dx, double dy) { apply(x); }

        @Override
        public boolean keyPressed(int key, int scanCode, int modifiers) {
            if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT) {
                double step = setting.getIncrement() > 0 ? setting.getIncrement() : (setting.getMax() - setting.getMin()) / 100;
                setting.set(setting.get() + (key == GLFW.GLFW_KEY_RIGHT ? step : -step));
                return true;
            }
            return super.keyPressed(key, scanCode, modifiers);
        }

        private void apply(double x) {
            setting.set(setting.getMin() + (setting.getMax() - setting.getMin()) * Mth.clamp((x - getX()) / width, 0, 1));
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }
    }
}
