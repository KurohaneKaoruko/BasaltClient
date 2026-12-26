package mc.basalt.addons.tfc.knapping;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;

public interface KnappingAccess {
    record Target(String id, Object key, Object recipe, ItemStack result, KnappingPattern pattern) {
        public Target { result = result.copy(); }
    }

    record View(Object context, int mask, boolean materialValid, boolean recipeValid, boolean resultMatches,
            int consumption, boolean consumeOnComplete, boolean creative, List<Target> targets, int left, int top) { }

    View observe(Minecraft client, Target target);
    boolean isScreen(Screen screen);
    boolean clickCell(Minecraft client, int cell);
    void invalidate();
}
