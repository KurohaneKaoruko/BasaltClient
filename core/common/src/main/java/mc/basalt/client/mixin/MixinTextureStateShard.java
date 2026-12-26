package mc.basalt.client.mixin;

import mc.basalt.client.accessor.RenderStateTextureAccessor;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Optional;

/** Reads the texture resource used by a text render state. */
@Mixin(RenderStateShard.TextureStateShard.class)
public interface MixinTextureStateShard extends RenderStateTextureAccessor {
    @Override
    @Accessor("texture")
    Optional<ResourceLocation> basalt$getTexture();
}
