package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.misc.Invincibility;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class MixinInvincibilityDamage {
    @Inject(method = "hurt", at = @At("HEAD"), cancellable = true)
    private void basalt$preventDamage(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ServerPlayer player && Invincibility.preventsDamage(player)) {
            cir.setReturnValue(false);
        }
    }

    @ModifyVariable(method = "hurt", at = @At("HEAD"), argsOnly = true, index = 2)
    private float basalt$scaleAttackDamage(float amount, DamageSource source) {
        return Invincibility.scaleDamage((LivingEntity) (Object) this, source, amount);
    }

    @Redirect(method = "checkTotemDeathProtection", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack basalt$totemForCheck(LivingEntity entity, InteractionHand hand) {
        ItemStack held = entity.getItemInHand(hand);
        return entity instanceof ServerPlayer player ? Invincibility.totemForCheck(player, held) : held;
    }
}
