package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockEntityRenderDispatcher.class)
public class MixinTweakBlockEntities {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void basalt$hideWorldBlockEntities(CallbackInfo ci) {
        if (TweakModule.enabled("DisableBlockEntityRendering")) ci.cancel();
    }

    @Inject(method = "renderItem", at = @At("HEAD"), cancellable = true)
    private void basalt$hideItemBlockEntities(CallbackInfoReturnable<Boolean> cir) {
        if (TweakModule.enabled("DisableBlockEntityRendering")) cir.setReturnValue(true);
    }
}
