package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.render.FluidVision;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ScreenEffectRenderer.class)
public abstract class MixinScreenEffectRenderer {
    @Inject(method = "renderScreenEffect", at = @At("HEAD"), cancellable = true)
    private static void basalt$clearFluidScreenEffects(Minecraft minecraft, PoseStack poseStack,
                                                       CallbackInfo ci) {
        if (minecraft.player != null
                && FluidVision.shouldClear(minecraft.gameRenderer.getMainCamera())) {
            ci.cancel();
        }
    }
}
