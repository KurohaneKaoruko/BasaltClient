/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientboundCustomPayloadPacket.class)
public interface CustomPayloadSessionAccess {
    @Accessor("data") FriendlyByteBuf basalt$sessionsData();
    @Accessor(value = "shouldRelease", remap = false) boolean basalt$sessionsOwnsData();
}
