/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.fabricmc.fabric.impl.networking.client.ClientNetworkingImpl;
import net.fabricmc.fabric.impl.networking.client.ClientPlayNetworkAddon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ClientNetworkingImpl.class, remap = false)
public abstract class FabricLoginAddonSessionMixin {
    // On 1.20.1 the play listener is constructed on Netty, before the first PLAY packet.
    // FabricPayloadSessionMixin installs the addon for INIT with the owner bound on the client thread.
    @Inject(method = "setClientPlayAddon", at = @At("HEAD"), cancellable = true)
    private static void basalt$sessionsKeepForegroundAddon(ClientPlayNetworkAddon addon, CallbackInfo ci) {
        if (addon != null && !SessionManager.get().isForegroundConnection(
                ((FabricNetworkAddonSessionAccess) (Object) addon).basalt$sessionsConnection())) ci.cancel();
    }
}
