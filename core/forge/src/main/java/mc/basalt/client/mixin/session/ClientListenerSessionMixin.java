/* SPDX-License-Identifier: GPL-3.0-only
 * Registry snapshots and respawn fix adapted from Tandem by releaseofliability (GPL-3.0).
 */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.world.entity.player.ProfileKeyPair;
import net.minecraft.world.level.block.Blocks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.stream.Stream;

@Mixin(ClientPacketListener.class)
public abstract class ClientListenerSessionMixin {
    @Unique private LocalPlayer basalt$sessionsPreviousPlayer;

    @Inject(method = "handleMovePlayer", at = @At("RETURN"))
    private void basalt$sessionsPositionApplied(CallbackInfo ci) {
        SessionManager.get().receivedPosition((ClientPacketListener) (Object) this);
    }

    @Inject(method = {"handleSetHealth", "handleSetExperience"}, at = @At("RETURN"))
    private void basalt$sessionsPlayerStateApplied(CallbackInfo ci) {
        SessionManager.get().receivedPlayerState((ClientPacketListener) (Object) this);
    }

    // 1.20.1 resets tags before the server's tag packet. An empty snapshot here would
    // force a full block cache rebuild on every packet until that packet arrives.
    @Redirect(method = "handleLogin", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/RegistryAccess$Frozen;registries()Ljava/util/stream/Stream;"))
    private Stream<RegistryAccess.RegistryEntry<?>> basalt$sessionsResetPrivateTags(RegistryAccess.Frozen access) {
        var entries = access.registries();
        if (!SessionManager.get().isBackgroundContext()) return entries;
        return entries.filter(entry -> BuiltInRegistries.REGISTRY.get(entry.key().location()) != entry.value());
    }

    // SessionCompatibility has verified identical shared tags before this packet is applied.
    // The initialized foreground block cache is valid for both connections.
    @Redirect(method = "handleUpdateTags", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/Blocks;rebuildCache()V"))
    private void basalt$sessionsKeepSharedBlockCache() {
        if (!SessionManager.get().isBackgroundContext()) Blocks.rebuildCache();
    }

    @Redirect(method = "handleUpdateTags", at = @At(value = "INVOKE",
            target = "Lnet/minecraftforge/eventbus/api/IEventBus;post(Lnet/minecraftforge/eventbus/api/Event;)Z", remap = false))
    private boolean basalt$sessionsKeepForegroundTagListeners(net.minecraftforge.eventbus.api.IEventBus bus,
                                                               net.minecraftforge.eventbus.api.Event event) {
        // The background registry/menu data above is still applied. Do not restart global JEI/UI caches.
        return !SessionManager.get().isBackgroundContext() && bus.post(event);
    }

    @Inject(method = {"<init>", "handleLogin", "handleUpdateTags"}, at = @At("RETURN"))
    private void basalt$sessionsTags(CallbackInfo ci) {
        SessionManager.get().captureTags((ClientPacketListener) (Object) this);
    }

    @Inject(method = "setKeyPair", at = @At("HEAD"), cancellable = true)
    private void basalt$sessionsAsyncSigningKey(ProfileKeyPair pair, CallbackInfo ci) {
        ClientPacketListener listener = (ClientPacketListener) (Object) this;
        if (SessionManager.get().routeTask(listener, () -> listener.setKeyPair(pair))) ci.cancel();
    }

    @Inject(method = "handleRespawn", at = @At("HEAD"))
    private void basalt$sessionsBeforeRespawn(ClientboundRespawnPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        basalt$sessionsPreviousPlayer = mc.isSameThread() ? mc.player : null;
    }

    @Inject(method = "handleRespawn", at = @At("RETURN"))
    private void basalt$sessionsAfterRespawn(ClientboundRespawnPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer previous = basalt$sessionsPreviousPlayer;
        basalt$sessionsPreviousPlayer = null;
        if (packet.shouldKeep((byte) 2) && previous != null && mc.player != null && previous != mc.player) {
            mc.player.setExperienceValues(previous.experienceProgress, previous.totalExperience, previous.experienceLevel);
        }
    }
}
