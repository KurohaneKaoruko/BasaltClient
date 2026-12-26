package mc.basalt.client.mixin;

import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sets the sampler before the first draw; render-state filtering reapplies it afterward. */
@Mixin(TextureManager.class)
public abstract class MixinTextureManager {
    @Inject(method = "register", at = @At("TAIL"))
    private void basalt$filterUiFontOnRegister(ResourceLocation id, AbstractTexture texture, CallbackInfo ci) {
        if ("basalt-client".equals(id.getNamespace()) && id.getPath().startsWith("ui/")) {
            texture.setFilter(true, false);
        }
    }
}
