package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.render.XRay;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Filter only the vanilla mesher's view, including its neighbor and visibility checks. */
@Mixin(RenderChunkRegion.class)
public abstract class MixinXRayRegion {
    @Inject(method = "getBlockState", at = @At("RETURN"), cancellable = true)
    private void basalt$renderState(CallbackInfoReturnable<BlockState> result) {
        BlockState state = result.getReturnValue();
        BlockState rendered = XRay.renderState(state);
        if (rendered != state) result.setReturnValue(rendered);
    }
}
