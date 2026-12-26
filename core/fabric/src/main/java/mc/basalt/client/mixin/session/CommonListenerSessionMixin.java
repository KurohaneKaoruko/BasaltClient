/* SPDX-License-Identifier: GPL-3.0-only
 * Resource-pack guard adapted from Tandem by releaseofliability (GPL-3.0).
 */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.network.protocol.common.ClientboundResourcePackPopPacket;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.network.protocol.common.ClientboundTransferPacket;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class CommonListenerSessionMixin {
    @Shadow @Final protected Connection connection;

    @Inject(method = "handleResourcePackPush", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsResourcePack(ClientboundResourcePackPushPacket packet, CallbackInfo ci) {
        PacketUtils.ensureRunningOnSameThread(packet, (ClientCommonPacketListenerImpl) (Object) this, Minecraft.getInstance());
        if (SessionManager.get().handleResourcePack(connection, packet)) ci.cancel();
    }

    @Inject(method = "handleResourcePackPop", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsKeepSharedPacks(ClientboundResourcePackPopPacket packet, CallbackInfo ci) {
        PacketUtils.ensureRunningOnSameThread(packet, (ClientCommonPacketListenerImpl) (Object) this, Minecraft.getInstance());
        if (SessionManager.get().suppressPackPop(connection)) ci.cancel();
    }

    @Inject(method = "handleTransfer", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsNoTransfer(ClientboundTransferPacket packet, CallbackInfo ci) {
        PacketUtils.ensureRunningOnSameThread(packet, (ClientCommonPacketListenerImpl) (Object) this, Minecraft.getInstance());
        if (SessionManager.get().rejectTransfer(connection)) ci.cancel();
    }
}
