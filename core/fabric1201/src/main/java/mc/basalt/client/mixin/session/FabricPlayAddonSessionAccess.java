/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import net.fabricmc.fabric.impl.networking.client.ClientPlayNetworkAddon;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ClientPlayNetworkAddon.class, remap = false)
public interface FabricPlayAddonSessionAccess {
    @Accessor("handler")
    ClientPacketListener basalt$sessionsHandler();
}
