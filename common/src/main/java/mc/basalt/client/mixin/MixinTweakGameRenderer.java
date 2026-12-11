package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.*;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class MixinTweakGameRenderer {
    @Inject(method = "render", at = @At("HEAD"))
    private void basalt$tweakFrame(CallbackInfo ci) {
        TweakDisplay.beginFrame();
    }
}
