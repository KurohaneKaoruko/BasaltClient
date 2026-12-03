package mc.basalt.client.gui;

import mc.basalt.client.system.config.ConfigManager;
import mc.basalt.client.ui.hud.HudElement;
import mc.basalt.client.ui.hud.HudManager;
import mc.basalt.client.ui.hud.elements.InfoElement;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.widget.UiKit;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.screens.Screen;

import java.util.List;

/** HUD 显示项、通知与位置编辑入口。 */
public final class HudSettingsScreen extends BasaltPanelScreen {
    private final Screen parent;

    public HudSettingsScreen(Screen parent) {
        super(Component.literal(Lang.get("HUD 设置", "HUD Settings")));
        this.parent = parent;
    }

    @Override
    protected int selectedPage() {
        return 1;
    }

    @Override
    protected void init() {
        beginLayout(Math.min(620, width - 16), Math.min(500, height - 16));
        HudManager hud = HudManager.get();
        InfoElement info = (InfoElement) hud.getByName("Info");

        header(Lang.get("显示总览", "Visibility"));
        addRow(List.of(
                toggle(Lang.get("显示全部 HUD", "Show all HUD"), hud::isVisible, hud::setVisible),
                toggle(Lang.get("显示通知", "Show notifications"), hud::isNotificationsVisible,
                        hud::setNotificationsVisible)));

        gap(8);
        header(Lang.get("HUD 组件", "HUD components"));
        addRow(List.of(
                toggleElement("Watermark", Lang.get("客户端标识", "Watermark"), hud),
                toggleElement("ArrayList", Lang.get("启用模块列表", "Enabled modules"), hud)));
        addRow(List.of(
                toggleElement("ArmorStatus", Lang.get("护甲状态", "Armor status"), hud),
                toggleElement("Info", Lang.get("信息栏", "Information block"), hud)));

        gap(8);
        header(Lang.get("信息内容", "Information items"));
        addRow(List.of(
                toggle(Lang.get("坐标", "Coordinates"), info::isCoordinatesVisible,
                        info::setCoordinatesVisible),
                toggle(Lang.get("FPS", "FPS"), info::isFpsVisible, info::setFpsVisible)));

        gap(8);
        header(Lang.get("布局", "Layout"));
        addWidget(new UiKit.ActionButton(0, 0, contentWidth, 20,
                () -> Lang.get("拖动编辑 HUD 位置", "Drag to position HUD elements"),
                () -> {
                    if (minecraft != null) {
                        minecraft.setScreen(new HudEditorScreen(this));
                    }
                }));
        gap(4);
        addWidget(new UiKit.ActionButton(0, 0, contentWidth, 20,
                () -> Lang.get("恢复 HUD 默认显示", "Restore default HUD visibility"), () -> {
                    hud.setVisible(true);
                    hud.setNotificationsVisible(true);
                    hud.getElements().forEach(element -> element.setEnabled(true));
                    info.setCoordinatesVisible(true);
                    info.setFpsVisible(true);
                    ConfigManager.save();
                }));
    }

    private UiKit.ToggleButton toggleElement(String name, String label, HudManager hud) {
        HudElement element = hud.getByName(name);
        return toggle(label, () -> element != null && element.isEnabled(),
                value -> {
                    if (element != null) {
                        element.setEnabled(value);
                    }
                });
    }

    private UiKit.ToggleButton toggle(String label, java.util.function.BooleanSupplier getter,
                        java.util.function.Consumer<Boolean> setter) {
        return new UiKit.ToggleButton(0, 0, contentWidth, 20,
                () -> label, getter, value -> {
                    setter.accept(value);
                    ConfigManager.save();
                });
    }

    @Override
    public void onClose() {
        ConfigManager.save();
        if (minecraft != null) {
            minecraft.setScreen(parent);
        }
    }
}
