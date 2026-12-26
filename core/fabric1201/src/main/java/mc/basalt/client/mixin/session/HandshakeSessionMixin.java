/* SPDX-License-Identifier: GPL-3.0-only
 * Adapted from Tandem by releaseofliability (GPL-3.0).
 */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientHandshakePacketListenerImpl.class)
public abstract class HandshakeSessionMixin {
    @Shadow @Final private Connection connection;
    @Shadow @Final private Minecraft minecraft;
    @Unique private User basalt$sessionsLoginUser;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void basalt$sessionsCaptureUser(CallbackInfo ci) {
        basalt$sessionsLoginUser = SessionManager.get().loginUser(connection, minecraft.getUser());
    }

    @Redirect(method = "authenticateServer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Minecraft;getUser()Lnet/minecraft/client/User;"))
    private User basalt$sessionsAuthenticateCapturedUser(Minecraft mc) {
        // Authentication runs on the IO pool and must never consult the currently active account.
        return basalt$sessionsLoginUser;
    }

    @Redirect(method = "handleGameProfile", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Minecraft;getTelemetryManager()Lnet/minecraft/client/telemetry/ClientTelemetryManager;"))
    private net.minecraft.client.telemetry.ClientTelemetryManager basalt$sessionsLoginTelemetry(Minecraft mc) {
        return SessionManager.get().loginTelemetry(connection, mc.getTelemetryManager());
    }
}
