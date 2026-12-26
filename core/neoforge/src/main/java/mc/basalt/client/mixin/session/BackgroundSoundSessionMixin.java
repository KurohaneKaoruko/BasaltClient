/* SPDX-License-Identifier: GPL-3.0-only
 * Adapted from Tandem by releaseofliability (GPL-3.0), using 1.21.1 void-returning sound APIs.
 */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.client.sounds.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SoundManager.class)
public abstract class BackgroundSoundSessionMixin {
    @Inject(method = {"play", "playDelayed", "queueTickingSound", "stop"}, at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsQuietBackground(CallbackInfo ci) {
        if (SessionManager.get().isBackgroundContext()) ci.cancel();
    }
}
