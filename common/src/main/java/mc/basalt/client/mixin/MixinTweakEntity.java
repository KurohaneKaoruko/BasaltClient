package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.*;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public class MixinTweakEntity {
    @Inject(method = "turn", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakTurn(double dx, double dy, CallbackInfo ci) {
        if (TweakInput.turn((Entity) (Object) this, dx, dy)) ci.cancel();
    }

    @Inject(method = "isInvisible", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakInvisible(CallbackInfoReturnable<Boolean> cir) {
        if (((Entity) (Object) this).level().isClientSide && TweakModule.enabled("InvisibleEntities")) cir.setReturnValue(false);
    }

    @Inject(method = "isPickable", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakDeadTarget(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof net.minecraft.world.entity.LivingEntity living && !living.isAlive()
                && living.level().isClientSide && TweakModule.enabled("DisableDeadMobTargeting")) cir.setReturnValue(false);
    }
}
