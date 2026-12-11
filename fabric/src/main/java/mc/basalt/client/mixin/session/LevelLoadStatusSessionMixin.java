/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import mc.basalt.client.session.SessionManager;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.LevelLoadStatusManager;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelLoadStatusManager.class)
public abstract class LevelLoadStatusSessionMixin {
    @Shadow @Final private ClientLevel level;
    @Shadow @Final private LocalPlayer player;

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;isSectionCompiled(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean basalt$sessionsBackgroundChunkReady(LevelRenderer renderer, BlockPos position, Operation<Boolean> original) {
        // An invisible world has no render submissions. Preserve WAITING_FOR_SERVER, but once
        // vanilla receives the loading packets, use actual chunk arrival instead of a rendered VBO.
        return SessionManager.get().isBackgroundContext() ? level.hasChunkAt(player.blockPosition()) : original.call(renderer, position);
    }
}
