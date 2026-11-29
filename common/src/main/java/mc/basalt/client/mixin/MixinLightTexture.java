package mc.basalt.client.mixin;

import mc.basalt.client.BasaltClient;
import net.minecraft.client.renderer.Lightmap;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fullbright (Luminance)：在光照贴图渲染前把光照状态拉满（方块光/天空光/环境亮度全开），
 * 26.3 的光照贴图由 LightmapRenderState 驱动，直接改状态即可，无需再拦截贴图生成。
 */
@Mixin(Lightmap.class)
public class MixinLightTexture {
    @Inject(method = "render", at = @At("HEAD"))
    private void onRenderLightmap(LightmapRenderState state, CallbackInfo ci) {
        if (BasaltClient.FULLBRIGHT_ENABLED) {
            state.needsUpdate = true;
            state.blockFactor = 1.0F;
            state.skyFactor = 1.0F;
            state.brightness = 1.0F;
            state.darknessEffectScale = 0.0F;
            state.bossOverlayWorldDarkening = 0.0F;
        }
    }
}
