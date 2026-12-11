package mc.basalt.client.ui.hud.elements;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.ui.hud.HudElement;
import mc.basalt.client.ui.hud.HudText;
import mc.basalt.client.ui.theme.ThemeManager;
import net.minecraft.client.gui.GuiGraphics;

import java.util.List;

public class WatermarkElement extends HudElement {
    public WatermarkElement() {
        super("Watermark", Anchor.TOP_LEFT, 2, 2);
    }

    private String text() {
        return BasaltClient.NAME + " v" + BasaltClient.displayVersion();
    }

    @Override
    public void render(GuiGraphics context, float tickDelta) {
        HudText.draw(context, getX(), getY(), List.of(text()), ThemeManager.get().accent());
    }

    @Override
    public int getWidth() {
        return HudText.width(List.of(text()));
    }

    @Override
    public int getHeight() {
        return HudText.height(1);
    }
}
