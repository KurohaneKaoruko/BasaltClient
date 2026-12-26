/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class BackgroundGameRendererSessionMixin {
    @Inject(method = {"displayItemActivation", "checkEntityPostEffect", "resetData"}, at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsNoBackgroundEffects(CallbackInfo ci) {
        if (SessionManager.get().isBackgroundContext()) ci.cancel();
    }
}
