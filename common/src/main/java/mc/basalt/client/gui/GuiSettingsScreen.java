package mc.basalt.client.gui;

import mc.basalt.client.system.config.ConfigManager;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.ui.widget.UiKit;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.screens.Screen;

import java.util.List;

/** ClickGUI 浏览、可读性与显示偏好。 */
public final class GuiSettingsScreen extends BasaltPanelScreen {
    private final Screen parent;
    private final ThemeManager theme = ThemeManager.get();

    public GuiSettingsScreen(Screen parent) {
        super(Component.literal(Lang.get("界面设置", "Interface settings")));
        this.parent = parent;
    }

    @Override
    protected void init() {
        beginLayout(Math.min(560, width - 32), Math.min(340, height - 32));

        header(Lang.get("模块浏览", "Module browsing"));
        addRow(List.of(
                toggle(Lang.get("仅显示已启用模块", "Only show enabled modules"),
                        theme::isOnlyEnabledModules, theme::setOnlyEnabledModules),
                toggle(Lang.get("显示模块说明悬浮提示", "Show module description tooltips"),
                        theme::isModuleTooltipsEnabled, theme::setModuleTooltipsEnabled)));
        addWidget(toggle(Lang.get("显示分类项目数量", "Show category item counts"),
                theme::isCategoryCountsEnabled, theme::setCategoryCountsEnabled));

        gap(4);
        header(Lang.get("可读性与背景", "Readability and background"));
        addRow(List.of(new UiKit.Slider(0, 0, 1, 22,
                () -> Lang.get("游戏背景遮罩", "Game backdrop dim"),
                0.0, 0.8, theme::getClickGuiBackdropAlpha,
                value -> theme.setClickGuiBackdropAlpha((float) value)),
                new UiKit.Slider(0, 0, 1, 22,
                () -> Lang.get("分类面板不透明度", "Category panel opacity"),
                0.2, 1.0, theme::getClickGuiPanelAlpha,
                value -> theme.setClickGuiPanelAlpha((float) value))));

        gap(4);
        header(Lang.get("界面语言", "Interface language"));
        addRow(List.of(new UiKit.ActionButton(0, 0, 1, 20,
                () -> Lang.get("当前语言：", "Language: ")
                        + (theme.getLanguage().equals(Lang.EN) ? "English" : "中文"),
                this::toggleLanguage),
                new UiKit.ActionButton(0, 0, 1, 20,
                        () -> Lang.get("恢复界面默认设置", "Restore interface defaults"),
                        this::restoreDefaults)));

        gap(2);
        note(Lang.get("快捷键  搜索 Ctrl+F   ·   关闭 Right Shift",
                "SHORTCUTS   Search Ctrl+F   ·   Close Right Shift"));
    }

    @Override
    protected int selectedPage() {
        return 4;
    }

    private UiKit.ToggleButton toggle(String label, java.util.function.BooleanSupplier getter,
                                      java.util.function.Consumer<Boolean> setter) {
        return new UiKit.ToggleButton(0, 0, contentWidth, 20, () -> label, getter, setter::accept);
    }

    private void restoreDefaults() {
        theme.setOnlyEnabledModules(false);
        theme.setModuleTooltipsEnabled(true);
        theme.setCategoryCountsEnabled(true);
        theme.setClickGuiBackdropAlpha(0.39f);
        theme.setClickGuiPanelAlpha(0.66f);
        theme.setLanguage(Lang.ZH);
        init();
    }

    private void toggleLanguage() {
        theme.setLanguage(theme.getLanguage().equals(Lang.EN) ? Lang.ZH : Lang.EN);
        init();
    }

    @Override
    public void onClose() {
        ConfigManager.save();
        if (minecraft != null) {
            minecraft.setScreen(parent);
        }
    }
}
