/* SPDX-License-Identifier: GPL-3.0-only
 * Adapted from Tandem's packet-context wrapper by releaseofliability (GPL-3.0).
 */
package mc.basalt.client.mixin.session;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import mc.basalt.client.session.SessionManager;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.util.thread.BlockableEventLoop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PacketUtils.class)
public abstract class PacketUtilsSessionMixin {
    // Wrap the entire queued lambda (method_11072), including vanilla's catch/onPacketError.
    // Capture ownership now: a late callback must not become unmanaged after its owner closes.
    @WrapOperation(method = "ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/util/thread/BlockableEventLoop;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/thread/BlockableEventLoop;executeIfPossible(Ljava/lang/Runnable;)V"))
    private static void basalt$sessionsQueuedDispatch(BlockableEventLoop<?> executor, Runnable runnable,
                                                      Operation<Void> original, Packet<?> packet,
                                                      PacketListener listener, BlockableEventLoop<?> eventLoop) {
        original.call(executor, SessionManager.get().contextualTask(listener, runnable));
    }
}
