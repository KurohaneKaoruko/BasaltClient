package mc.basalt.client.gui;

import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.ui.widget.ClickGuiLayout;
import mc.basalt.client.ui.widget.UiKit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;

/** Shared full-screen navigation for ClickGUI and its first-level pages. */
final class ClickGuiNavigation {
    private static final int PAGE_COUNT = 5;

    private ClickGuiNavigation() {
    }

    static void render(GuiGraphics graphics, int mouseX, int mouseY, int screenWidth,
                       int screenHeight, int selectedPage) {
        ClickGuiLayout.Frame frame = ClickGuiLayout.frame(screenWidth, screenHeight);
        int available = Math.max(1, frame.navWidth() - (PAGE_COUNT - 1) * ClickGuiLayout.NAV_GAP);
        int buttonWidth = Math.max(1, available / PAGE_COUNT);
        graphics.fill(frame.navX(), frame.navY(), frame.navX() + frame.navWidth(),
                frame.navY() + ClickGuiLayout.NAV_HEIGHT, 0xD9000000);
        for (int index = 0; index < PAGE_COUNT; index++) {
            int x = frame.navX() + index * (buttonWidth + ClickGuiLayout.NAV_GAP);
            int y = frame.navY();
            boolean selected = index == selectedPage;
            boolean hover = contains(mouseX, mouseY, x, y, buttonWidth, ClickGuiLayout.NAV_HEIGHT);
            if (selected || hover) {
                graphics.fill(x, y, x + buttonWidth, y + ClickGuiLayout.NAV_HEIGHT,
                        tint(ThemeManager.get().accent(), selected ? 210 : 90));
                graphics.fill(x + 1, y + 1, x + buttonWidth - 1,
                        y + ClickGuiLayout.NAV_HEIGHT - 1,
                        selected ? 0xFF17111F : 0xFF100D14);
            }
            String label = UiKit.fitText(label(index), Math.max(1, buttonWidth - 8));
            UiKit.drawCenteredText(graphics, label, x + buttonWidth / 2, y + 7,
                    selected || hover ? 0xFFF4EFFA : 0xFFB7B1BF);
        }
    }

    static int pageAt(double mouseX, double mouseY, int screenWidth, int screenHeight) {
        ClickGuiLayout.Frame frame = ClickGuiLayout.frame(screenWidth, screenHeight);
        int available = Math.max(1, frame.navWidth() - (PAGE_COUNT - 1) * ClickGuiLayout.NAV_GAP);
        int buttonWidth = Math.max(1, available / PAGE_COUNT);
        for (int index = 0; index < PAGE_COUNT; index++) {
            int x = frame.navX() + index * (buttonWidth + ClickGuiLayout.NAV_GAP);
            if (contains(mouseX, mouseY, x, frame.navY(), buttonWidth, ClickGuiLayout.NAV_HEIGHT)) {
                return index;
            }
        }
        return -1;
    }

    static void open(Minecraft minecraft, Screen parent, int page) {
        if (minecraft == null || page < 0 || page >= PAGE_COUNT) {
            return;
        }
        minecraft.setScreen(switch (page) {
            case 0 -> BasaltClickGUI.INSTANCE;
            case 1 -> new HudSettingsScreen(parent);
            case 2 -> new ThemeScreen(parent);
            case 3 -> new PresetScreen(parent);
            case 4 -> new GuiSettingsScreen(parent);
            default -> parent;
        });
    }

    private static String label(int index) {
        return switch (index) {
            case 0 -> "ClickGUI";
            case 1 -> "HUD";
            case 2 -> Lang.get("主题", "Theme");
            case 3 -> Lang.get("预设", "Presets");
            case 4 -> Lang.get("设置", "Settings");
            default -> "";
        };
    }

    private static boolean contains(double x, double y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }

    private static int tint(int color, int alpha) {
        return (alpha << 24) | (color & 0x00FFFFFF);
    }
}
