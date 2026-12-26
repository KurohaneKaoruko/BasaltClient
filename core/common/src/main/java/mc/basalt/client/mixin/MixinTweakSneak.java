package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public class MixinTweakSneak {
    @Inject(method = "isAboveGround", at = @At("HEAD"), cancellable = true)
    private void basalt$oldSneakEdge(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this == Minecraft.getInstance().player && TweakModule.enabled("Sneak1152"))
            cir.setReturnValue(((Player) (Object) this).onGround());
    }
}
