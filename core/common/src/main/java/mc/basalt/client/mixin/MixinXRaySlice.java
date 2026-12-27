package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.render.XRay;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Optional renderer snapshots. Their (x,y,z) lookup keeps its name across mapping namespaces. */
@Pseudo
@Mixin(targets = {
        "me.jellysquid.mods.sodium.client.world.WorldSlice",
        "net.caffeinemc.mods.sodium.client.world.LevelSlice",
        "org.embeddedt.embeddium.impl.world.WorldSlice"
}, remap = false)
public abstract class MixinXRaySlice {
    // A name-only selector can match the BlockPos overload first. The mesh loop calls the int overload.
    @Inject(method = {"getBlockState(III)Lnet/minecraft/world/level/block/state/BlockState;",
            "getBlockState(III)Lnet/minecraft/class_2680;"},
            at = @At("RETURN"), cancellable = true, require = 0, remap = false)
    private void basalt$renderSliceState(int x, int y, int z, CallbackInfoReturnable<BlockState> result) {
        BlockState state = result.getReturnValue();
        BlockState rendered = XRay.renderState(state);
        if (rendered != state) result.setReturnValue(rendered);
    }
}
