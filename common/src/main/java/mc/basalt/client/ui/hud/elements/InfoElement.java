package mc.basalt.client.ui.hud.elements;

import mc.basalt.client.gui.HudEditorScreen;
import mc.basalt.client.ui.hud.HudElement;
import mc.basalt.client.ui.hud.HudText;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.List;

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

    private List<String> lines() {
        List<String> lines = new ArrayList<>(2);
        if (coordinatesVisible) lines.add(coordsText());
        if (fpsVisible) lines.add(fpsText());
        if (lines.isEmpty() && HudEditorScreen.isActive()) lines.add("(无信息项)");
        return lines;
    }

    @Override
    public void render(GuiGraphics context, float tickDelta) {
        HudText.draw(context, getX(), getY(), lines(), 0xFFAAAAAA);
    }

    @Override
    public int getWidth() {
        return HudText.width(lines());
    }

    @Override
    public int getHeight() {
        return HudText.height(lines().size());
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
