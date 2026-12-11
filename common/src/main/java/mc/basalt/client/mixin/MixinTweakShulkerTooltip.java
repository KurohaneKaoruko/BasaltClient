package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ShulkerBoxBlock.class)
public class MixinTweakShulkerTooltip {
    @Inject(method = "appendHoverText", at = @At("HEAD"), cancellable = true)
    private void basalt$hideContentsText(CallbackInfo ci) {
        if (TweakModule.enabled("DisableShulkerTooltip")) ci.cancel();
    }
}
