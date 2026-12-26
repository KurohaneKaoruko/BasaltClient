/* SPDX-License-Identifier: GPL-3.0-only
 * Registry snapshots and respawn fix adapted from Tandem by releaseofliability (GPL-3.0).
 */
package mc.basalt.client.mixin.session;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import mc.basalt.client.session.SessionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.world.entity.player.ProfileKeyPair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientListenerSessionMixin {
    @Inject(method = {"<init>", "handleUpdateTags"}, at = @At("RETURN"))
    private void basalt$sessionsTags(CallbackInfo ci) {
        SessionManager.get().captureTags((ClientPacketListener) (Object) this);
    }

    @WrapMethod(method = "setKeyPair")
    private void basalt$sessionsAsyncSigningKey(ProfileKeyPair pair, Operation<Void> original) {
        SessionManager.get().dispatch((ClientPacketListener) (Object) this, () -> original.call(pair));
    }

    @WrapMethod(method = "handleRespawn")
    private void basalt$sessionsRespawn(ClientboundRespawnPacket packet, Operation<Void> original) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer previous = mc.isSameThread() ? mc.player : null;
        original.call(packet);
        if (packet.shouldKeep((byte) 2) && previous != null && mc.player != null && previous != mc.player) {
            mc.player.setExperienceValues(previous.experienceProgress, previous.totalExperience, previous.experienceLevel);
        }
    }
}
