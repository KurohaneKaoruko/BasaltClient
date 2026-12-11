package mc.basalt.client.gui;

import net.minecraft.client.gui.screens.Screen;

public class HudEditorScreen extends IndependentUiScreen {
    private static boolean active;

    public HudEditorScreen() { this(null); }
    public HudEditorScreen(Screen parent) { super(Page.HUD_EDITOR, parent); }
    public static boolean isActive() { return active; }
    public static void setIndependentActive(boolean value) { active = value; }
}
