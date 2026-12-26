package mc.basalt.client.mixin;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.session.SessionIsolation;
import mc.basalt.client.system.modules.ai.AIControl;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * NoSlow：物品使用时的移动减速系数 0.2 → 1.0（不减速）。
 */
@Mixin(LocalPlayer.class)
public class MixinLocalPlayer {
    @Inject(method = "tick", at = @At("HEAD"))
    private void basalt$accountBeforeTick(CallbackInfo ci) {
        mc.basalt.client.system.modules.ai.FabricAIActor.beforeLocalTick((LocalPlayer) (Object) this);
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void basalt$accountAfterTick(CallbackInfo ci) {
        mc.basalt.client.system.modules.ai.FabricAIActor.afterLocalTick((LocalPlayer) (Object) this);
    }

    @ModifyConstant(method = "aiStep", constant = @Constant(floatValue = 0.2f))
    private float modifySlowdown(float original) {
        if (!SessionIsolation.isBackgroundContext() && BasaltClient.NOSLOW_ENABLED) {
            return 1.0f;
        }
        return original;
    }

    // Separate AI movement steps must not become vanilla's double-tap sprint gesture.
    @Inject(method = "hasEnoughImpulseToStartSprinting", at = @At("HEAD"), cancellable = true)
    private void basalt$preventAiMovementAutoSprint(CallbackInfoReturnable<Boolean> cir) {
        if (!SessionIsolation.isBackgroundContext() && AIControl.isMovementActive()) cir.setReturnValue(false);
    }
}
