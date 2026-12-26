package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SectionRenderDispatcher.RenderSection.class)
public class MixinTweakEdgeChunks {
    @Inject(method = "hasAllNeighbors", at = @At("HEAD"), cancellable = true)
    private void basalt$renderLoadedEdge(CallbackInfoReturnable<Boolean> cir) {
        if (TweakModule.enabled("RenderEdgeChunks")) cir.setReturnValue(true);
    }
}
