/* SPDX-License-Identifier: GPL-3.0-only
 * Resource-pack guard adapted from Tandem by releaseofliability (GPL-3.0).
 */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.network.protocol.game.ClientboundResourcePackPacket;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class CommonListenerSessionMixin {
    @Shadow @Final private Connection connection;

    @Inject(method = "handleResourcePack", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsResourcePack(ClientboundResourcePackPacket packet, CallbackInfo ci) {
        PacketUtils.ensureRunningOnSameThread(packet, (ClientPacketListener) (Object) this, Minecraft.getInstance());
        if (SessionManager.get().handleResourcePack(connection, packet)) ci.cancel();
    }
}
