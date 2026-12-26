package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientLevel.class)
public class MixinTweakClientLevel {
    @Inject(method = "unload", at = @At("HEAD"))
    private void basalt$saveUnloadedChunk(net.minecraft.world.level.chunk.LevelChunk chunk, CallbackInfo ci) {
        mc.basalt.client.worlddownload.WorldDownloadService.unload((ClientLevel) (Object) this, chunk);
    }
    @Inject(method = "getSkyDarken", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakSky(CallbackInfoReturnable<Float> cir) { if (TweakModule.enabled("DisableSkyDarkness")) cir.setReturnValue(1.0f); }
}
