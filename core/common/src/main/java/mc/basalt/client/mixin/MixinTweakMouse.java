package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakInventory;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public class MixinTweakMouse {
    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void basalt$inventoryRows(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (TweakInventory.scroll(vertical)) ci.cancel();
    }
}
