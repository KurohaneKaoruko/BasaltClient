/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.fabricmc.fabric.impl.networking.AbstractChanneledNetworkAddon;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AbstractChanneledNetworkAddon.class, remap = false)
public abstract class FabricPayloadSessionMixin {
    @Shadow @Final protected Connection connection;

    @Inject(method = "handle", at = @At("HEAD"), cancellable = true, remap = false)
    private void basalt$sessionsRejectUnsafePayload(CustomPacketPayload payload, CallbackInfoReturnable<Boolean> cir) {
        if (SessionManager.get().rejectCustomPayload(connection, payload)) cir.setReturnValue(true);
    }
}
