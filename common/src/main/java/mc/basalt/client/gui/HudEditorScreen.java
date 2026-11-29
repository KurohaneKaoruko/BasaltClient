package mc.basalt.client.gui;

import java.util.List;
import mc.basalt.client.system.config.ConfigManager;
import mc.basalt.client.ui.hud.HudElement;
import mc.basalt.client.ui.hud.HudManager;
import mc.basalt.client.ui.notifications.NotificationManager;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.utils.GuiUtil;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

public class HudEditorScreen extends Screen {
    private static boolean active;
    private HudElement dragging;
    private int dragOffsetX;
    private int dragOffsetY;

    public HudEditorScreen() {
        super(Component.literal("HUD 编辑器"));
    }

    public static boolean isActive() {
        return active;
    }

    @Override
    protected void init() {
        active = true;
        this.dragging = null;
    }

    @Override
    public void removed() {
        active = false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        this.extractBackground(context, mouseX, mouseY, delta);
        HudManager.get().render(context, delta);

        for (HudElement element : HudManager.get().getElements()) {
            int w = Math.max(element.getWidth(), 10);
            int h = Math.max(element.getHeight(), 8);
            int border = element.isEnabled() ? ThemeManager.get().accent() : 0xFF707070;
            GuiUtil.border(context, element.getX(), element.getY(), w, h, border);
            String label = element.getName() + (element.isEnabled() ? "" : " (隐藏)");
            int labelWidth = this.font.width(label);
            context.fill(element.getX(), element.getY() - 10, element.getX() + labelWidth + 4, element.getY() - 1, 0x9A000000);
            context.text(this.font, label, element.getX() + 2, element.getY() - 9, border);
        }

        context.centeredText(this.font, Component.literal("拖拽: 移动  |  右键: 显示/隐藏  |  ESC: 退出并保存"),
                this.width / 2, this.height - 14, 0xFFB0B0B0);
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubled) {
        HudElement hit = findElementAt(event.x(), event.y());
        if (hit != null && event.button() == 0) {
            dragging = hit;
            dragOffsetX = (int) (event.x() - hit.getX());
            dragOffsetY = (int) (event.y() - hit.getY());
            return true;
        } else if (hit != null && event.button() == 1) {
            hit.toggle();
            return true;
        }
        return super.mouseClicked(event, doubled);
    }

    @Override
    public boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent event, double deltaX, double deltaY) {
        if (dragging != null && event.button() == 0) {
            int x = Mth.clamp((int) event.x() - dragOffsetX, 0, Math.max(0, this.width - 10));
            int y = Mth.clamp((int) event.y() - dragOffsetY, 0, Math.max(0, this.height - 10));
            dragging.dragTo(x, y, this.width, this.height);
            return true;
        }
        return super.mouseDragged(event, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent event) {
        if (dragging != null && event.button() == 0) {
            dragging = null;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public void onClose() {
        ConfigManager.save();
        NotificationManager.success("HUD 编辑器", "布局已保存");
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(null);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private HudElement findElementAt(double mouseX, double mouseY) {
        List<HudElement> elements = HudManager.get().getElements();
        for (int i = elements.size() - 1; i >= 0; i--) {
            HudElement element = elements.get(i);
            int w = Math.max(element.getWidth(), 10);
            int h = Math.max(element.getHeight(), 8);
            if (mouseX >= element.getX() && mouseX <= element.getX() + w
                    && mouseY >= element.getY() && mouseY <= element.getY() + h) {
                return element;
            }
        }
        return null;
    }
}
