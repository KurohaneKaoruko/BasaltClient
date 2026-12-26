/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import net.fabricmc.fabric.impl.networking.client.ClientConfigurationNetworkAddon;
import net.fabricmc.fabric.impl.networking.client.ClientNetworkingImpl;
import net.fabricmc.fabric.impl.networking.client.ClientPlayNetworkAddon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ClientNetworkingImpl.class, remap = false)
public interface FabricNetworkingSessionAccess {
    @Accessor("currentPlayAddon")
    static ClientPlayNetworkAddon basalt$sessionsPlay() { throw new AssertionError(); }

    @Accessor("currentPlayAddon")
    static void basalt$sessionsPlay(ClientPlayNetworkAddon addon) { throw new AssertionError(); }

    @Accessor("currentConfigurationAddon")
    static ClientConfigurationNetworkAddon basalt$sessionsConfiguration() { throw new AssertionError(); }

    @Accessor("currentConfigurationAddon")
    static void basalt$sessionsConfiguration(ClientConfigurationNetworkAddon addon) { throw new AssertionError(); }
}
