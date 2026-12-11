package mc.basalt.client.system.modules.tweaks;

import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.Setting;

import java.util.List;

/** A visible master switch; each child keeps its own persisted selection and parameters. */
public final class TweakGroup extends Module {
    private final List<TweakModule> options;
    private final String englishDescription;

    TweakGroup(String name, String displayName, Category category, List<TweakModule> options) {
        super(name, displayName, "左键控制整组，右键分别选择子功能和参数。关闭总开关会暂停整组，保留子功能选择。", category);
        this.options = List.copyOf(options);
        englishDescription = "Left click controls this group. Right click selects its features and values. Disabling the master preserves those selections.";
    }

    public List<TweakModule> options() { return options; }
    public String englishDescription() { return englishDescription; }

    public void resetOptions() {
        for (TweakModule option : options) {
            option.disable();
            option.getSettings().forEach(Setting::reset);
        }
    }
}
