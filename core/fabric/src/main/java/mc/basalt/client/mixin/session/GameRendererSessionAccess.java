/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import net.minecraft.client.gui.MapRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(GameRenderer.class)
public interface GameRendererSessionAccess {
    @Mutable @Accessor("mapRenderer") void basalt$sessionsMaps(MapRenderer renderer);
    @Mutable @Accessor("itemInHandRenderer") void basalt$sessionsHands(ItemInHandRenderer renderer);
}
