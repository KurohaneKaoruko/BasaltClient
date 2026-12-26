/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import mc.basalt.client.session.SessionManager;
import net.fabricmc.fabric.impl.networking.client.ClientPlayNetworkAddon;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ClientPlayNetworkAddon.class, remap = false)
public abstract class FabricPlayReceiveSessionMixin {
    @WrapOperation(method = "receive(Lnet/fabricmc/fabric/api/client/networking/v1/ClientPlayNetworking$PlayPayloadHandler;Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Minecraft;execute(Ljava/lang/Runnable;)V", remap = true), remap = false)
    private void basalt$sessionsScopeFabricReceive(Minecraft client, Runnable task, Operation<Void> original) {
        ClientCommonPacketListenerImpl handler = ((FabricCommonNetworkAddonSessionAccess) (Object) this).basalt$sessionsHandler();
        original.call(client, SessionManager.get().contextualTask(handler, task));
    }
}
