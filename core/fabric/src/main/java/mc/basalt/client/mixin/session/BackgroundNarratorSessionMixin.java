/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.client.GameNarrator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameNarrator.class)
public abstract class BackgroundNarratorSessionMixin {
    @Inject(method = {"say", "sayChat", "sayNow", "clear"}, at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsNoBackgroundNarration(CallbackInfo ci) {
        if (SessionManager.get().isBackgroundContext()) ci.cancel();
    }
}
