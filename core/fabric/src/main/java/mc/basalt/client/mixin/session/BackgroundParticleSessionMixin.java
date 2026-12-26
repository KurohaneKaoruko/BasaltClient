/* SPDX-License-Identifier: GPL-3.0-only
 * Adapted from Tandem by releaseofliability (GPL-3.0).
 */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ParticleEngine.class)
public abstract class BackgroundParticleSessionMixin {
    @Inject(method = "createParticle", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsNoParticle(CallbackInfoReturnable<Particle> cir) {
        if (SessionManager.get().isBackgroundContext()) cir.setReturnValue(null);
    }

    @Inject(method = {"add", "createTrackingEmitter"}, at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsNoEmitter(CallbackInfo ci) {
        if (SessionManager.get().isBackgroundContext()) ci.cancel();
    }
}
