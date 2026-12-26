/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.client.multiplayer.TagCollector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TagCollector.class)
public abstract class TagCollectorSessionMixin {
    // Keep tag binding and loader events. Only the matching built-in caches are already populated.
    @Inject(method = "refreshBuiltInTagDependentData", at = @At("HEAD"), cancellable = true)
    private static void basalt$sessionsReuseTagCaches(CallbackInfo ci) {
        if (SessionManager.get().canReuseTagCaches()) ci.cancel();
    }
}
