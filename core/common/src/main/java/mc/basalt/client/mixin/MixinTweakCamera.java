package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakInput;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class MixinTweakCamera {
    @Shadow protected abstract void setRotation(float yaw, float pitch);
    @Inject(method = "setup", at = @At("TAIL"))
    private void basalt$tweakElytraCamera(CallbackInfo ci) {
        if (TweakInput.cameraActive()) setRotation(TweakInput.cameraYaw(), TweakInput.cameraPitch());
    }
}
