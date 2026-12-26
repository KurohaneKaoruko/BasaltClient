/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.util.thread.BlockableEventLoop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Minecraft.execute queues nested work through tell, which mods can also call directly. */
@Mixin(BlockableEventLoop.class)
public abstract class ClientTaskSessionMixin {
    @ModifyVariable(method = "tell(Ljava/lang/Runnable;)V", at = @At("HEAD"), argsOnly = true)
    private Runnable basalt$sessionsKeepTaskOwner(Runnable task) {
        if (!((Object) this instanceof Minecraft)) return task;
        return SessionManager.get().backgroundTask(task);
    }
}
