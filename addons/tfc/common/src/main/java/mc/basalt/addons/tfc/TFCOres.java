package mc.basalt.addons.tfc;

import mc.basalt.client.utils.AddonOres;

/** TFC 3/4 use ore/[grade_]mineral/rock and ore/small_mineral for surface samples. */
public final class TFCOres {
    private TFCOres() { }

    public static void register() {
        AddonOres.register(id -> id.getNamespace().equals("tfc") && id.getPath().startsWith("ore/"));
    }
}
