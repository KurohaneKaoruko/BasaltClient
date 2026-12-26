/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Covers direct loader dispatch as well as Connection.genericsFtw. */
@Mixin({ClientCommonPacketListenerImpl.class, ClientConfigurationPacketListenerImpl.class})
public abstract class NeoForgePayloadSessionMixin {
    @Inject(method = "handleCustomPayload(Lnet/minecraft/network/protocol/common/ClientboundCustomPayloadPacket;)V",
            at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsGuardPayload(ClientboundCustomPayloadPacket packet, CallbackInfo ci) {
        var listener = (CommonSessionAccess) this;
        if (SessionManager.get().rejectCustomPayload(listener.basalt$sessionsConnection(), packet.payload())) ci.cancel();
    }
}
