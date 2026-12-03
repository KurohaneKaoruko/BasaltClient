package mc.basalt.client.ui.hud.elements;

import mc.basalt.client.gui.HudEditorScreen;
import mc.basalt.client.ui.hud.HudElement;
import mc.basalt.client.ui.widget.UiKit;
import net.minecraft.client.gui.GuiGraphics;

public class InfoElement extends HudElement {
    private boolean coordinatesVisible = true;
    private boolean fpsVisible = true;

    public InfoElement() {
        super("Info", Anchor.BOTTOM_LEFT, 2, -2);
    }

    private String fpsText() {
        return "FPS: " + mc.getFps();
    }

    private String coordsText() {
        if (mc.player == null) {
            return "XYZ: -";
        }
        return String.format("XYZ: %.1f %.1f %.1f", mc.player.getX(), mc.player.getY(), mc.player.getZ());
    }

    @Override
    public void render(GuiGraphics context, float tickDelta) {
        if (coordinatesVisible && fpsVisible) {
            UiKit.drawText(context, coordsText(), getX(), getY(), 0xAAAAAA);
            UiKit.drawText(context, fpsText(), getX(), getY() + UiKit.UI_LINE_HEIGHT + 2, 0xAAAAAA);
        } else if (coordinatesVisible) {
            UiKit.drawText(context, coordsText(), getX(), getY(), 0xAAAAAA);
        } else if (fpsVisible) {
            UiKit.drawText(context, fpsText(), getX(), getY(), 0xAAAAAA);
        } else if (HudEditorScreen.isActive()) {
            UiKit.drawText(context, "(无信息项)", getX(), getY(), 0x707070);
        }
    }

    @Override
    public int getWidth() {
        if (coordinatesVisible && fpsVisible) {
            return Math.max(UiKit.textWidth(fpsText()), UiKit.textWidth(coordsText()));
        }
        if (coordinatesVisible) {
            return UiKit.textWidth(coordsText());
        }
        return fpsVisible ? UiKit.textWidth(fpsText()) : UiKit.textWidth("(无信息项)");
    }

    @Override
    public int getHeight() {
        if (coordinatesVisible && fpsVisible) {
            return UiKit.UI_LINE_HEIGHT * 2 + 2;
        }
        return UiKit.UI_LINE_HEIGHT;
    }

    public boolean isCoordinatesVisible() {
        return coordinatesVisible;
    }

    public void setCoordinatesVisible(boolean coordinatesVisible) {
        this.coordinatesVisible = coordinatesVisible;
    }

    public boolean isFpsVisible() {
        return fpsVisible;
    }

    public void setFpsVisible(boolean fpsVisible) {
        this.fpsVisible = fpsVisible;
    }
}
