package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.resources.sounds.SoundInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SoundManager.class)
public class MixinTweakSound {
    @Inject(method = "play", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakPortalSound(SoundInstance sound, CallbackInfo ci) {
        if (TweakModule.enabled("DisablePortalSound") && sound.getLocation().getPath().startsWith("block.portal.")) ci.cancel();
    }
}
