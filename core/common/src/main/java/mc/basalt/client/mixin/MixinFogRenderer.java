package mc.basalt.client.mixin;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import mc.basalt.client.system.modules.render.FluidVision;
import mc.basalt.client.system.modules.render.FluidVisionPolicy;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FogRenderer.class)
public abstract class MixinFogRenderer {
    @Inject(method = "setupFog", at = @At("TAIL"))
    private static void basalt$extendFluidView(Camera camera, FogRenderer.FogMode mode,
                                               float viewDistance, boolean thickFog,
                                               float partialTick, CallbackInfo ci) {
        if (FluidVision.shouldClear(camera)) {
            var range = FluidVisionPolicy.clearFog(viewDistance, RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd());
            RenderSystem.setShaderFogStart(range.start());
            RenderSystem.setShaderFogEnd(range.end());
            RenderSystem.setShaderFogShape(FogShape.CYLINDER);
        }
        Minecraft client = Minecraft.getInstance();
        if (mc.basalt.client.system.modules.tweaks.TweakModule.enabled("DisableDistanceFog")
                || mc.basalt.client.system.modules.tweaks.TweakModule.enabled("DisableNetherFog")
                && client.level != null && client.level.dimension().equals(net.minecraft.world.level.Level.NETHER)
                || mc.basalt.client.system.modules.tweaks.TweakModule.enabled("DisableBossFog")
                && client.gui.getBossOverlay().shouldCreateWorldFog()) {
            RenderSystem.setShaderFogStart(Float.MAX_VALUE);
            RenderSystem.setShaderFogEnd(Float.MAX_VALUE);
        }
    }
}
