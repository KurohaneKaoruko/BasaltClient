/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.fabricmc.fabric.impl.networking.client.ClientPlayNetworkAddon;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ClientPlayNetworkAddon.class, remap = false)
public abstract class FabricPayloadSessionMixin {
    @Inject(method = "lateInit", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsScopePlayInit(CallbackInfo ci) {
        SessionManager manager = SessionManager.get();
        ClientPacketListener handler = ((FabricPlayAddonSessionAccess) (Object) this).basalt$sessionsHandler();
        if (manager.isForegroundConnection(handler.getConnection()) || manager.isBackgroundContext()) return;
        ClientPlayNetworkAddon addon = (ClientPlayNetworkAddon) (Object) this;
        manager.dispatch(handler, () -> {
            FabricNetworkingSessionAccess.basalt$sessionsPlay(addon);
            addon.lateInit();
        });
        ci.cancel();
    }

    @Inject(method = "handle",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void basalt$sessionsRejectUnsafePayload(ClientboundCustomPayloadPacket packet,
                                                     CallbackInfoReturnable<Boolean> cir) {
        var connection = ((FabricNetworkAddonSessionAccess) (Object) this).basalt$sessionsConnection();
        if (SessionManager.get().rejectCustomPayload(connection, packet.getIdentifier())) cir.setReturnValue(true);
    }

    @Redirect(method = "schedule", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Minecraft;execute(Ljava/lang/Runnable;)V", remap = true), remap = false)
    private void basalt$sessionsScopeFabricTask(Minecraft client, Runnable task) {
        ClientPacketListener handler = ((FabricPlayAddonSessionAccess) (Object) this).basalt$sessionsHandler();
        client.execute(SessionManager.get().contextualTask(handler, task));
    }
}
