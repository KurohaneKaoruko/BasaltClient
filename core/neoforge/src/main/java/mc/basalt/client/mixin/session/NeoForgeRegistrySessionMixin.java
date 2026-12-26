/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handlers.ClientPayloadHandler;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.payload.FrozenRegistrySyncCompletedPayload;
import net.neoforged.neoforge.registries.RegistryManager;
import net.neoforged.neoforge.registries.RegistrySnapshot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.Set;

/** Neither applying a second snapshot nor reverting it on failure is safe for another live world. */
@Mixin(value = ClientPayloadHandler.class, remap = false)
public abstract class NeoForgeRegistrySessionMixin {
    @Shadow @Final private static Set<ResourceLocation> toSynchronize;
    @Shadow @Final private static Map<ResourceLocation, RegistrySnapshot> synchronizedRegistries;

    @Inject(method = "handle(Lnet/neoforged/neoforge/network/payload/FrozenRegistrySyncCompletedPayload;Lnet/neoforged/neoforge/network/handling/IPayloadContext;)V",
            at = @At("HEAD"), cancellable = true)
    private static void basalt$sessionsKeepRegistryIds(FrozenRegistrySyncCompletedPayload payload, IPayloadContext context, CallbackInfo ci) {
        if (!SessionManager.get().sharesRegistries()) return;
        var installed = RegistryManager.takeSnapshot(RegistryManager.SnapshotType.SYNC_TO_CLIENT);
        boolean matches = toSynchronize.isEmpty() && synchronizedRegistries.entrySet().stream().allMatch(entry -> {
            var incoming = entry.getValue();
            var current = installed.get(entry.getKey());
            return incoming != null && current != null && incoming.getIds().equals(current.getIds())
                    && incoming.getAliases().equals(current.getAliases());
        });
        toSynchronize.clear();
        synchronizedRegistries.clear();
        if (matches) context.reply(FrozenRegistrySyncCompletedPayload.INSTANCE);
        else SessionManager.get().rejectRegistrySync(context.connection());
        ci.cancel();
    }
}
