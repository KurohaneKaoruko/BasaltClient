package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakInput;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public class MixinTweakReach {
    @Inject(method = "blockInteractionRange", at = @At("RETURN"), cancellable = true)
    private void basalt$blockRange(CallbackInfoReturnable<Double> cir) {
        Player player = (Player) (Object) this;
        if (player == Minecraft.getInstance().player || player.getServer() == Minecraft.getInstance().getSingleplayerServer())
            cir.setReturnValue(TweakInput.reach("BlockReachOverride", cir.getReturnValue()));
    }

    @Inject(method = "entityInteractionRange", at = @At("RETURN"), cancellable = true)
    private void basalt$entityRange(CallbackInfoReturnable<Double> cir) {
        Player player = (Player) (Object) this;
        if (player == Minecraft.getInstance().player || player.getServer() == Minecraft.getInstance().getSingleplayerServer())
            cir.setReturnValue(TweakInput.reach("EntityReachOverride", cir.getReturnValue()));
    }
}
