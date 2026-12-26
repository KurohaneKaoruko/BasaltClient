package mc.basalt.client.system.modules;

import java.util.List;

/** A presentation group; modules keep their existing categories and persistence keys. */
public record ModuleSection(String id, String name, String englishName, List<Module> modules) {
    public ModuleSection {
        modules = List.copyOf(modules);
    }
}
