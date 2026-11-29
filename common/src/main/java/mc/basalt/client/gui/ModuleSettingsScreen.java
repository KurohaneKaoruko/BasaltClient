package mc.basalt.client.gui;

import mc.basalt.client.event.events.MouseEvent;
import mc.basalt.client.system.config.ConfigManager;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.movement.Scaffold;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.system.settings.Setting;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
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
    private static final int ROW_HEIGHT = 22;
    private static final int GAP = 6;
    private static final int PADDING = 12;

    private final Module module;
    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();
    private final List<AbstractWidget> footer = new ArrayList<>();
    private final boolean startBinding;
    private List<FormattedCharSequence> description = List.of();
    private boolean initialized;
    private boolean waitingForBind;
    private Button bindButton;
    private int windowX, windowY, windowWidth, windowHeight;
    private int bodyTop, bodyBottom, contentHeight, scrollOffset;

    private record Row(AbstractWidget widget, int offset) {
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
        setFocused(null);
        clearWidgets();
        rows.clear();
        footer.clear();
        windowWidth = Math.min(460, width - 16);
        windowHeight = Math.min(380, height - 16);
        windowX = (width - windowWidth) / 2;
        windowY = (height - windowHeight) / 2;
        int contentWidth = windowWidth - PADDING * 2;
        description = font.split(Component.literal(Lang.moduleDescription(module)), contentWidth);
        bodyTop = windowY + 35 + Math.min(2, description.size()) * font.lineHeight + 8;
        if (module instanceof Scaffold) {
            bodyTop += 14;
        }
        bodyBottom = windowY + windowHeight - 42;

        int columns = contentWidth >= 300 ? 2 : 1;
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
        graphics.fill(0, 0, width, height, 0xB00B0D13);
        graphics.fill(windowX, windowY, windowX + windowWidth, windowY + windowHeight, 0xFA151820);
        GuiUtil.border(graphics, windowX, windowY, windowWidth, windowHeight, 0xFF343B49);
        graphics.fill(windowX, windowY, windowX + 3, windowY + 27, accent());
        graphics.drawString(font, Lang.moduleDisplayName(module), windowX + PADDING, windowY + 11, 0xFFF0F2F7);
        int y = windowY + 35;
        for (FormattedCharSequence line : description.stream().limit(2).toList()) {
            graphics.drawString(font, line, windowX + PADDING, y, 0xFF9DA7B8);
            y += font.lineHeight;
        }
        if (module instanceof Scaffold scaffold) {
            graphics.drawString(font, Lang.get("铺路状态：", "Scaffold: ") + scaffold.getStatus(),
                    windowX + PADDING, bodyTop - 14, accent());
        }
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
        if (waitingForBind) {
            graphics.renderTooltip(font, Component.literal(Lang.get("按键或鼠标绑定；ESC / Delete 清除", "Press a key or mouse button; ESC / Delete clears")), mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (waitingForBind && button >= 0 && button <= GLFW.GLFW_MOUSE_BUTTON_LAST) {
            module.setKey(MouseEvent.encode(button));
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
        if (waitingForBind) {
            if (key != GLFW.GLFW_KEY_UNKNOWN) {
                module.setKey(key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_DELETE ? -1 : key);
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
    }

    private static int accent() {
        return ThemeManager.get().accent();
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) { }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { if (minecraft != null) minecraft.setScreen(parent); }
    @Override public void removed() { ConfigManager.save(); super.removed(); }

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
            graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), hover ? 0xFF303B4E : 0xFF232936);
            GuiUtil.border(graphics, getX(), getY(), getWidth(), getHeight(), hover ? accent() : 0xFF3A4454);
            String text = font.plainSubstrByWidth(getMessage().getString(), Math.max(1, getWidth() - 12));
            graphics.drawCenteredString(font, text, getX() + getWidth() / 2, getY() + 7, 0xFFE4E9F2);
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
            graphics.fill(getX(), getY(), getX() + width, getY() + height, 0xFF232936);
            graphics.fill(getX(), getY() + height - 3, getX() + (int) (width * progress), getY() + height, accent());
            GuiUtil.border(graphics, getX(), getY(), width, height, isHoveredOrFocused() ? accent() : 0xFF3A4454);
            String value = BigDecimal.valueOf(setting.get()).stripTrailingZeros().toPlainString();
            graphics.drawString(font, setting.getName(), getX() + 8, getY() + 7, 0xFFBBC5D6);
            graphics.drawString(font, value, getX() + width - font.width(value) - 8, getY() + 7, 0xFFFFFFFF);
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
