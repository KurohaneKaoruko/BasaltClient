package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.movement.ElytraFly;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Replace only the local pilot's movement vector, retaining vanilla collision and glide lifecycle. */
@Mixin(LivingEntity.class)
public abstract class MixinElytraTravel {
    @Unique private Vec3 basalt$elytraMovement;

    @Inject(method = "travel", at = @At("HEAD"))
    private void basalt$planElytraMovement(Vec3 input, CallbackInfo ci) {
        basalt$elytraMovement = ElytraFly.plannedMovement((LivingEntity) (Object) this);
    }

    @ModifyArg(method = "travel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"), index = 1)
    private Vec3 basalt$applyElytraMovement(Vec3 original) {
        if (basalt$elytraMovement == null) return original;
        ((LivingEntity) (Object) this).setDeltaMovement(basalt$elytraMovement);
        return basalt$elytraMovement;
    }
}
