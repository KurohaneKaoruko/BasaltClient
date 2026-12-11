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
import net.minecraft.network.protocol.login.ClientboundLoginCompressionPacket;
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
        if (SessionManager.get().rejectUnsupportedPacket(listener, packet)) return;
        // Compression changes the Netty decoder for the immediately following frame. It only
        // touches this channel and MUST stay synchronous on Netty, with no Minecraft bind.
        if (packet instanceof ClientboundLoginCompressionPacket) {
            original.call(packet, listener);
            return;
        }
        SessionManager.get().dispatch(listener, () -> {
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
