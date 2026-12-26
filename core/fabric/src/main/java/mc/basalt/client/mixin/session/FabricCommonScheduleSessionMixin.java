/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.fabricmc.fabric.impl.networking.client.ClientCommonNetworkAddon", remap = false)
public abstract class FabricCommonScheduleSessionMixin {
    @Shadow @Final protected ClientCommonPacketListenerImpl handler;
    @Shadow @Final protected Minecraft client;

    @Inject(method = "schedule", at = @At("HEAD"), cancellable = true, remap = false)
    private void basalt$sessionsScopeFabricTask(Runnable task, CallbackInfo ci) {
        client.execute(SessionManager.get().contextualTask(handler, task));
        ci.cancel();
    }
}
