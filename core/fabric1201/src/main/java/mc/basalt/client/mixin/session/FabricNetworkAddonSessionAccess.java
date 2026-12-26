/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import net.fabricmc.fabric.impl.networking.AbstractChanneledNetworkAddon;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = AbstractChanneledNetworkAddon.class, remap = false)
public interface FabricNetworkAddonSessionAccess {
    @Accessor("connection")
    Connection basalt$sessionsConnection();
}
