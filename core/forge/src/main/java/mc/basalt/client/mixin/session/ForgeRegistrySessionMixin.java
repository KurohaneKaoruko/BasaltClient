/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.HandshakeHandler;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.RegistryManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/** Re-injecting an identical snapshot resets global object holders and fires remap events mid-game. */
@Mixin(value = HandshakeHandler.class, remap = false)
public abstract class ForgeRegistrySessionMixin {
    @Shadow @Final private Connection manager;
    @Shadow private Map<ResourceLocation, ForgeRegistry.Snapshot> registrySnapshots;

    @Inject(method = "handleRegistryLoading", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsReuseRegistries(CallbackInfoReturnable<Boolean> cir) {
        if (!SessionManager.get().sharesRegistries()) return;
        var installed = RegistryManager.ACTIVE.takeSnapshot(false);
        boolean matches = registrySnapshots != null && installed.keySet().equals(registrySnapshots.keySet())
                && registrySnapshots.entrySet().stream().allMatch(entry -> {
                    var incoming = entry.getValue();
                    var current = installed.get(entry.getKey());
                    return incoming != null && current != null && incoming.ids.equals(current.ids) && incoming.aliases.equals(current.aliases)
                            && incoming.blocked.equals(current.blocked) && incoming.overrides.equals(current.overrides);
                });
        if (!matches) {
            // Falling through would reset global object holders before discovering a mismatch.
            SessionManager.get().rejectRegistrySync(manager);
            cir.setReturnValue(false);
            return;
        }
        cir.setReturnValue(true);
    }
}
