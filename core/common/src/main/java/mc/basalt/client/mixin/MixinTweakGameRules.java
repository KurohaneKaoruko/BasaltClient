package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import mc.basalt.client.system.modules.tweaks.TweakWorld;
import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRules.class)
public class MixinTweakGameRules {
    @Inject(method = "getInt", at = @At("RETURN"), cancellable = true)
    private void basalt$commandVolume(GameRules.Key<GameRules.IntegerValue> key, CallbackInfoReturnable<Integer> cir) {
        if (key == GameRules.RULE_COMMAND_MODIFICATION_BLOCK_LIMIT && TweakWorld.local("FillCloneLimit"))
            cir.setReturnValue(Math.max(cir.getReturnValue(), TweakModule.integer("FillCloneLimit", "Limit")));
    }
}
