package mc.basalt.client.mixin;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import mc.basalt.client.system.modules.render.FluidVision;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FogRenderer.class)
public abstract class MixinFogRenderer {
    @Inject(method = "setupColor", at = @At("TAIL"))
    private static void basalt$neutralFluidClearColor(Camera camera, float partialTick,
                                                       net.minecraft.client.multiplayer.ClientLevel level,
                                                       int renderDistance, float darkenWorldAmount,
                                                       CallbackInfo ci) {
        if (FluidVision.shouldClear(camera)) {
            RenderSystem.clearColor(0.0f, 0.0f, 0.0f, 0.0f);
        }
    }

    @Inject(method = "levelFogColor", at = @At("TAIL"))
    private static void basalt$neutralFluidShaderFog(CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        if (FluidVision.shouldClear(minecraft.gameRenderer.getMainCamera())) {
            RenderSystem.setShaderFogColor(0.0f, 0.0f, 0.0f);
        }
    }

    @Inject(method = "setupFog", at = @At("TAIL"))
    private static void basalt$extendFluidView(Camera camera, FogRenderer.FogMode mode,
                                               float viewDistance, boolean thickFog,
                                               float partialTick, CallbackInfo ci) {
        if (FluidVision.shouldClear(camera)) {
            RenderSystem.setShaderFogStart(-8.0f);
            RenderSystem.setShaderFogEnd(Math.max(1.0f, viewDistance * 0.5f));
            RenderSystem.setShaderFogShape(FogShape.SPHERE);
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
