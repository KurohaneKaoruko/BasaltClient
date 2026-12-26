package mc.basalt.client.gui;

import mc.basalt.client.system.modules.Module;
import net.minecraft.client.gui.screens.Screen;

public class ModuleSettingsScreen extends IndependentUiScreen {
    public ModuleSettingsScreen(Module module, Screen parent) {
        this(module, parent, false);
    }

    public ModuleSettingsScreen(Module module, Screen parent, boolean startBinding) {
        super(Page.MODULE_SETTINGS, parent);
        selectModule(module, startBinding);
    }
}
