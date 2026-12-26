/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import mc.basalt.client.session.SessionManager;
import net.fabricmc.fabric.impl.registry.sync.RegistrySyncManager;
import net.fabricmc.fabric.impl.registry.sync.RemapException;
import net.fabricmc.fabric.impl.registry.sync.RemappableRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** A second account must validate the installed IDs, never remap a live foreground world. */
@Mixin(value = RegistrySyncManager.class, remap = false)
public abstract class FabricRegistrySessionMixin {
    @Inject(method = "apply", at = @At("HEAD"), cancellable = true)
    private static void basalt$sessionsKeepRegistryIds(Map<ResourceLocation, Object2IntMap<ResourceLocation>> mappings,
                                                      RemappableRegistry.RemapMode mode, CallbackInfo ci) throws RemapException {
        if (mode != RemappableRegistry.RemapMode.REMOTE || !SessionManager.get().sharesRegistries()) return;
        if (mappings == null) throw new RemapException("Missing shared registry mappings for this account.");
        for (var entry : mappings.entrySet()) {
            Registry<?> registry = BuiltInRegistries.REGISTRY.get(entry.getKey());
            if (registry == null || !basalt$sessionsSameIds(registry, entry.getValue())) {
                throw new RemapException("This account requires different shared registry mappings. Close the other sessions before joining it.");
            }
        }
        ci.cancel();
    }

    @Unique
    private static <T> boolean basalt$sessionsSameIds(Registry<T> registry, Object2IntMap<ResourceLocation> mappings) {
        if (mappings == null) return false;
        for (var entry : mappings.object2IntEntrySet()) {
            if (!registry.containsKey(entry.getKey()) || registry.getId(registry.get(entry.getKey())) != entry.getIntValue()) return false;
        }
        return true;
    }
}
