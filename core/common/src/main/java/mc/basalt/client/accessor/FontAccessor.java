package mc.basalt.client.accessor;

import net.minecraft.client.gui.font.FontSet;
import net.minecraft.resources.ResourceLocation;

/** Runtime view of the native font resolver used by Minecraft's Font. */
public interface FontAccessor {
    FontSet basalt$getFontSet(ResourceLocation font);

    boolean basalt$filterFishyGlyphs();
}
