/* SPDX-License-Identifier: GPL-3.0-only
 * Packet-context design adapted from Tandem by releaseofliability (GPL-3.0).
 * 1.21.1 has Connection.genericsFtw, not the later PacketProcessor.
 */
package mc.basalt.client.mixin.session;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import mc.basalt.client.session.SessionManager;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.login.ClientboundLoginCompressionPacket;
import net.minecraft.network.protocol.login.ClientboundLoginDisconnectPacket;
import net.minecraft.server.RunningOnDifferentThreadException;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
public abstract class ConnectionSessionMixin {
    @WrapOperation(method = "genericsFtw", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/Packet;handle(Lnet/minecraft/network/PacketListener;)V"))
    private static void basalt$sessionsDispatch(Packet<?> packet, PacketListener listener, Operation<Void> original) {
        SessionManager sessions = SessionManager.get();
        if (sessions.rejectUnsupportedPacket(listener, packet)) return;
        // Connection-only packets must not wait for a different account's world to load.
        if (sessions.usesNativePacketHandling(listener) || packet instanceof ClientboundLoginCompressionPacket
                || packet instanceof ClientboundKeepAlivePacket || packet instanceof ClientboundLoginDisconnectPacket
                || packet instanceof ClientboundDisconnectPacket) {
            original.call(packet, listener);
            return;
        }
        sessions.dispatch(listener, () -> {
            try {
                original.call(packet, listener);
            } catch (RunningOnDifferentThreadException handoff) {
                throw handoff;
            } catch (Exception failure) {
                listener.onPacketError(packet, failure);
            }
        });
    }

    @Inject(method = "handleDisconnection", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsDisconnect(CallbackInfo ci) {
        if (SessionManager.get().onDisconnected((Connection) (Object) this)) ci.cancel();
    }
}
