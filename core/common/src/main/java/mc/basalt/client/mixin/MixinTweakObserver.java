package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakWorld;
import net.minecraft.world.level.block.ObserverBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ObserverBlock.class)
public class MixinTweakObserver {
    @Inject(method = "startSignal", at = @At("HEAD"), cancellable = true)
    private void basalt$observerPulse(CallbackInfo ci) {
        if (TweakWorld.local("DisableObserver")) ci.cancel();
    }
}
