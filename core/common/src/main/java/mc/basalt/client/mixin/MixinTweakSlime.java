package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.SlimeBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SlimeBlock.class)
public abstract class MixinTweakSlime extends HalfTransparentBlock {
    protected MixinTweakSlime(BlockBehaviour.Properties properties) { super(properties); }

    @Inject(method = "stepOn", at = @At("HEAD"), cancellable = true)
    private void basalt$slimeSlowdown(Level level, BlockPos pos, BlockState state, Entity entity, CallbackInfo ci) {
        if (!level.isClientSide || entity != Minecraft.getInstance().player || !TweakModule.enabled("DisableSlimeSlowdown")) return;
        super.stepOn(level, pos, state, entity);
        ci.cancel();
    }
}
