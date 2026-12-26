package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.render.Fullbright;
import net.minecraft.client.renderer.LightTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(LightTexture.class)
public class MixinLightTexture {
    // Let vanilla recalculate and upload every lightmap. No captured locals or frozen texture on mode changes.
    @ModifyArg(method = "updateLightTexture", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/NativeImage;setPixelRGBA(III)V"), index = 2)
    private int basalt$filterLight(int color) {
        return Fullbright.lightColor(color);
    }
}
