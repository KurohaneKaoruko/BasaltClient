package mc.basalt.client.mixin;

import mc.basalt.client.accessor.FontAccessor;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Adds the public runtime view used by Basalt's UI font wrapper. */
@Mixin(Font.class)
public interface MixinFontAccessor extends FontAccessor {
    @Override
    @Invoker("getFontSet")
    FontSet basalt$getFontSet(ResourceLocation font);

    @Override
    @Accessor("filterFishyGlyphs")
    boolean basalt$filterFishyGlyphs();
}
