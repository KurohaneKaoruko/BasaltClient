package mc.basalt.client.mixin;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.system.modules.render.XRay;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Block.class)
public class MixinBlock {
    // 26.3：shouldRenderFace 签名 (BlockState state, BlockState otherState, Direction side)
    @Inject(method = "shouldRenderFace", at = @At("HEAD"), cancellable = true)
    private static void shouldRenderFace(BlockState state, BlockState otherState, Direction side,
            CallbackInfoReturnable<Boolean> cir) {
        if (BasaltClient.XRAY_ENABLED) {
            cir.setReturnValue(XRay.isOre(state.getBlock()));
        }
    }
}
