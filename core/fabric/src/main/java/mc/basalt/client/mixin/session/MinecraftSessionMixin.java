/* SPDX-License-Identifier: GPL-3.0-only
 * Context/lifecycle guards adapted from Tandem by releaseofliability (GPL-3.0).
 */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftSessionMixin {
    @Inject(method = "setLevel", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsSetLevel(ClientLevel level, ReceivingLevelScreen.Reason reason, CallbackInfo ci) {
        if (SessionManager.get().setSessionLevel(level)) ci.cancel();
    }

    @Inject(method = "clearClientLevel", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsClearLevel(Screen screen, CallbackInfo ci) {
        if (SessionManager.get().clearSessionLevel(screen)) ci.cancel();
    }

    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsBackgroundScreen(Screen screen, CallbackInfo ci) {
        if (SessionManager.get().isBackgroundContext()) {
            // Retain per-session death/container/load state without touching the foreground mouse or UI.
            ((Minecraft) (Object) this).screen = screen;
            ci.cancel();
        }
    }

    @Inject(method = "forceSetScreen", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsNoBackgroundRender(Screen screen, CallbackInfo ci) {
        if (SessionManager.get().isBackgroundContext()) {
            ((Minecraft) (Object) this).screen = screen;
            ci.cancel();
        }
    }

    @Inject(method = "setCameraEntity", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsBackgroundCamera(Entity camera, CallbackInfo ci) {
        if (SessionManager.get().isBackgroundContext()) {
            ((Minecraft) (Object) this).cameraEntity = camera;
            ci.cancel();
        }
    }

    @Inject(method = "clearDownloadedResourcePacks", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsKeepResourcePacks(CallbackInfo ci) {
        if (SessionManager.get().isBackgroundContext()) ci.cancel();
    }

    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;Z)V", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsDisconnect(Screen screen, boolean transferring, CallbackInfo ci) {
        if (SessionManager.get().beforeDisconnect(screen)) ci.cancel();
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void basalt$sessionsClose(CallbackInfo ci) {
        if (((Minecraft) (Object) this).isSameThread()) SessionManager.get().closeAll();
    }

    @Inject(method = "onResourceLoadFinished", at = @At("TAIL"))
    private void basalt$sessionsReload(CallbackInfo ci) {
        SessionManager.get().reloadRenderContexts();
    }
}
