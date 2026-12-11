package mc.basalt.client.accessor;

import net.minecraft.resources.ResourceLocation;

import java.util.Optional;

/** Runtime view of a texture render state's resource ID. */
public interface RenderStateTextureAccessor {
    Optional<ResourceLocation> basalt$getTexture();
}
