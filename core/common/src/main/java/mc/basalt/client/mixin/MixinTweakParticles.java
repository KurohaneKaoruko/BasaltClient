package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ParticleEngine.class)
public class MixinTweakParticles {
    @Unique private int basalt$explosionCount;
    @Inject(method = "createParticle", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakParticle(ParticleOptions type, double x, double y, double z, double dx, double dy, double dz, CallbackInfoReturnable<Particle> cir) {
        boolean cancel = TweakModule.enabled("DisableParticles");
        if (type.getType() == ParticleTypes.EXPLOSION || type.getType() == ParticleTypes.EXPLOSION_EMITTER) {
            cancel |= TweakModule.enabled("ReducedExplosionParticles") && ++basalt$explosionCount % 4 != 0;
        }
        if (TweakModule.enabled("DisableFirstPersonEffectParticles") && type.getType() == ParticleTypes.ENTITY_EFFECT) {
            var client = Minecraft.getInstance();
            cancel |= client.player != null && client.options.getCameraType().isFirstPerson() && client.player.distanceToSqr(x, y, z) < 2;
        }
        if (cancel) cir.setReturnValue(null);
    }
    @Inject(method = {"destroy", "crack"}, at = @At("HEAD"), cancellable = true)
    private void basalt$tweakBreakParticles(CallbackInfo ci) {
        if (TweakModule.enabled("DisableParticles") || TweakModule.enabled("DisableBlockBreakParticles")) ci.cancel();
    }
}
