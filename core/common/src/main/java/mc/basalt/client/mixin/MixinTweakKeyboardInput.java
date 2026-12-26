package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.Input;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
public class MixinTweakKeyboardInput {
    @Inject(method = "tick", at = @At("TAIL"))
    private void basalt$tweakMovement(boolean slow, float multiplier, CallbackInfo ci) {
        TweakInput.movement((Input) (Object) this, slow, multiplier);
    }
}
