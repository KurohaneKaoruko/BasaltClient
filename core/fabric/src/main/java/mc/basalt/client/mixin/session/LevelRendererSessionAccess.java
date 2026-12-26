/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.mixin.session;

import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LevelRenderer.class)
public interface LevelRendererSessionAccess {
    @Accessor("starBuffer") VertexBuffer basalt$sessionsStars();
    @Accessor("skyBuffer") VertexBuffer basalt$sessionsSky();
    @Accessor("darkBuffer") VertexBuffer basalt$sessionsDarkSky();
    @Accessor("cloudBuffer") VertexBuffer basalt$sessionsClouds();
}
