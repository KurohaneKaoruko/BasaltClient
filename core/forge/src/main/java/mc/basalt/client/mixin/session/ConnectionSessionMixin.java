/* SPDX-License-Identifier: GPL-3.0-only
 * Packet-context design adapted from Tandem by releaseofliability (GPL-3.0).
 * 1.20.1 dispatches through Connection.genericsFtw and PacketUtils.
 */
package mc.basalt.client.mixin.session;

import com.mojang.logging.LogUtils;
import io.netty.channel.Channel;
import mc.basalt.client.session.SessionManager;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.PacketListener;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import net.minecraft.network.protocol.login.ClientboundGameProfilePacket;
import net.minecraft.network.protocol.login.ClientboundLoginCompressionPacket;
import net.minecraft.network.protocol.login.ClientboundLoginDisconnectPacket;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.server.RunningOnDifferentThreadException;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.slf4j.Logger;

@Mixin(Connection.class)
public abstract class ConnectionSessionMixin {
    @Unique private static final Logger basalt$sessionsLogger = LogUtils.getLogger();
    @Shadow private Channel channel;
    @Shadow private void sendPacket(Packet<?> packet, PacketSendListener listener) { throw new AssertionError(); }

    // Vanilla's first login can race channelActive, just like an additional account.
    // Queue the protocol checks with the writes, after activation and the public send hooks.
    @Inject(method = "sendPacket", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsOrderLogin(Packet<?> packet, PacketSendListener listener, CallbackInfo ci) {
        if (!(packet instanceof ServerboundHelloPacket)
                && !(packet instanceof ClientIntentionPacket intention && intention.getIntention() == ConnectionProtocol.LOGIN)) return;
        if (channel.eventLoop().inEventLoop()) return;
        channel.eventLoop().execute(() -> sendPacket(packet, listener));
        ci.cancel();
    }

    @Redirect(method = "genericsFtw", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/Packet;handle(Lnet/minecraft/network/PacketListener;)V"))
    private static <T extends PacketListener> void basalt$sessionsDispatch(Packet<T> packet, T listener) {
        SessionManager sessions = SessionManager.get();
        if (sessions.rejectUnsupportedPacket(listener, packet)) {
            sessions.discardPacket(packet);
            return;
        }
        // 1.20.1 can decode PLAY in the same read as login success. Install the new
        // protocol and listener immediately, and record disconnects before channel close.
        if (sessions.usesNativePacketHandling(listener) || packet instanceof ClientboundGameProfilePacket
                || packet instanceof ClientboundLoginCompressionPacket || packet instanceof ClientboundKeepAlivePacket
                || packet instanceof ClientboundLoginDisconnectPacket || packet instanceof ClientboundDisconnectPacket) {
            if (packet instanceof ClientboundLoginDisconnectPacket login) sessions.serverDisconnect(listener, login.getReason());
            if (packet instanceof ClientboundDisconnectPacket play) sessions.serverDisconnect(listener, play.getReason());
            packet.handle(listener);
            return;
        }
        sessions.dispatchPacket(listener, packet, () -> {
            try {
                packet.handle(listener);
            } catch (RunningOnDifferentThreadException handoff) {
                throw handoff;
            } catch (Exception failure) {
                sessions.discardPacket(packet);
                StackTraceElement[] trace = failure.getStackTrace();
                basalt$sessionsLogger.warn("Managed account packet {} failed ({}) at {}", packet.getClass().getName(),
                        failure.getClass().getName(), trace.length == 0 ? "unknown" : trace[0]);
                // The queued task no longer has Netty's exception wrapper. Fail this
                // connection without exposing a different account or exception text.
                Connection owner = listener instanceof CommonSessionAccess play ? play.basalt$sessionsConnection()
                        : listener instanceof HandshakeSessionAccess login ? login.basalt$sessionsConnection() : null;
                if (owner != null) owner.disconnect(Component.literal("Could not process this account's server packet."));
                else throw new IllegalStateException("Packet dispatch failed", failure);
            }
        });
    }

    @Inject(method = "handleDisconnection", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsDisconnect(CallbackInfo ci) {
        if (SessionManager.get().onDisconnected((Connection) (Object) this)) ci.cancel();
    }
}
