package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakDisplay;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiGraphics.class)
public class MixinTweakTooltip {
    @Inject(method = "renderTooltip(Lnet/minecraft/client/gui/Font;Lnet/minecraft/world/item/ItemStack;II)V", at = @At("TAIL"))
    private void basalt$tweakPreview(Font font, ItemStack stack, int x, int y, CallbackInfo ci) {
        TweakDisplay.tooltip((GuiGraphics) (Object) this, stack, x, y);
    }
}
