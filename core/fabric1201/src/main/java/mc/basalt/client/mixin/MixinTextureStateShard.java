package mc.basalt.client.mixin;

import mc.basalt.client.accessor.RenderStateTextureAccessor;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Optional;

/** Avoids a direct Java reference to this protected nested Minecraft class. */
@Mixin(targets = "net.minecraft.client.renderer.RenderStateShard$TextureStateShard")
public interface MixinTextureStateShard extends RenderStateTextureAccessor {
    @Override
    @Accessor("texture")
    Optional<ResourceLocation> basalt$getTexture();
}
