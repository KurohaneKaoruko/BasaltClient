package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.ai.AIAccounts;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Integrated AI players never run the login callbacks that initialize FTB Teams and Quests. */
@Pseudo
@Mixin(targets = "dev.architectury.hooks.level.entity.PlayerHooks", remap = false)
public abstract class MixinArchitecturyPlayerHooks {
    @Inject(method = "isFake", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void basalt$recognizeSimulatedPlayer(Player player, CallbackInfoReturnable<Boolean> result) {
        if (AIAccounts.isSimulated(player)) result.setReturnValue(true);
    }
}
