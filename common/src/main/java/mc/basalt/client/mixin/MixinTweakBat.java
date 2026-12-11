package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakWorld;
import net.minecraft.world.entity.ambient.Bat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Bat.class)
public class MixinTweakBat {
    @Inject(method = "checkBatSpawnRules", at = @At("HEAD"), cancellable = true)
    private static void basalt$batSpawn(CallbackInfoReturnable<Boolean> cir) {
        if (TweakWorld.local("DisableBatSpawning")) cir.setReturnValue(false);
    }
}
