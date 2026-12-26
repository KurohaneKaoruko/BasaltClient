/* SPDX-License-Identifier: GPL-3.0-only
 * Adapted from Tandem by releaseofliability (GPL-3.0).
 */
package mc.basalt.client.mixin.session;

import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientCommonPacketListenerImpl.class)
public interface CommonSessionAccess {
    @Accessor("connection") Connection basalt$sessionsConnection();
}
