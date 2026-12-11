package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import mc.basalt.client.system.modules.tweaks.TweakWorld;
import net.minecraft.world.level.block.SculkSensorBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SculkSensorBlock.class)
public class MixinTweakSculk {
    @Inject(method = "getActiveTicks", at = @At("HEAD"), cancellable = true)
    private void basalt$sensorPulse(CallbackInfoReturnable<Integer> cir) {
        if (TweakWorld.local("SculkPulseLength")) cir.setReturnValue(TweakModule.integer("SculkPulseLength", "Ticks"));
    }
}
