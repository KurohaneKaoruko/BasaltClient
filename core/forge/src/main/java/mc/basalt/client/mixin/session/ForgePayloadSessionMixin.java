/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.network.Connection;
import net.minecraftforge.network.ICustomPacket;
import net.minecraftforge.network.NetworkHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Ignore delayed channel callbacks from connections that have already been closed. */
@Mixin(value = NetworkHooks.class, remap = false)
public abstract class ForgePayloadSessionMixin {
    @Inject(method = "onCustomPayload", at = @At("HEAD"), cancellable = true)
    private static void basalt$sessionsGuardPayload(ICustomPacket<?> packet, Connection connection,
                                                    CallbackInfoReturnable<Boolean> cir) {
        if (SessionManager.get().rejectCustomPayload(connection, packet.getName())) cir.setReturnValue(true);
    }
}
