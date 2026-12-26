/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ToastComponent.class)
public abstract class BackgroundToastSessionMixin {
    @Inject(method = "addToast", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsNoBackgroundToast(CallbackInfo ci) {
        if (SessionManager.get().isBackgroundContext()) ci.cancel();
    }
}
