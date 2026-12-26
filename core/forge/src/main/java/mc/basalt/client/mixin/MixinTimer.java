package mc.basalt.client.mixin;

import mc.basalt.client.BasaltClient;
import net.minecraft.client.Timer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Timer.class)
public class MixinTimer {
    @Shadow public float tickDelta;

    // Scale before vanilla accumulates partialTick and computes this frame's tick count.
    @Inject(method = "advanceTime", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/Timer;lastMs:J", opcode = Opcodes.PUTFIELD))
    private void basalt$scaleTicks(long timeMillis, CallbackInfoReturnable<Integer> cir) {
        tickDelta *= BasaltClient.TIMER;
    }
}
