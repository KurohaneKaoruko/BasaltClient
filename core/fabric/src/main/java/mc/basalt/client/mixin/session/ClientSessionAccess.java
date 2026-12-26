/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.LevelLoadStatusManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientPacketListener.class)
public interface ClientSessionAccess {
    @Accessor("serverChunkRadius") int basalt$sessionsViewDistance();
    @Accessor("levelLoadStatusManager") LevelLoadStatusManager basalt$sessionsLoadStatus();
}
