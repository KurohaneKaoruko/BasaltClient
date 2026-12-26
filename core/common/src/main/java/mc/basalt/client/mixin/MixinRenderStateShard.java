package mc.basalt.client.mixin;

import mc.basalt.client.accessor.RenderStateTextureAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

/** Applies smooth sampling only to Basalt's dynamically baked UI font atlases. */
@Mixin(RenderStateShard.class)
public abstract class MixinRenderStateShard {
    @Inject(method = "setupRenderState", at = @At("TAIL"))
    private void basalt$filterUiFontAtlas(CallbackInfo ci) {
        if (!(this instanceof RenderStateTextureAccessor accessor)) {
            return;
        }
        Optional<ResourceLocation> texture = accessor.basalt$getTexture();
        if (texture.isEmpty()) {
            return;
        }
        ResourceLocation id = texture.get();
        if (!"basalt-client".equals(id.getNamespace()) || !id.getPath().startsWith("ui/")) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            minecraft.getTextureManager().getTexture(id).setFilter(true, false);
        }
    }
}
