/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "net.fabricmc.fabric.impl.networking.client.ClientCommonNetworkAddon", remap = false)
public interface FabricCommonNetworkAddonSessionAccess {
    @Accessor(value = "handler", remap = false)
    ClientCommonPacketListenerImpl basalt$sessionsHandler();
}
