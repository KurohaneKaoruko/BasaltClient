package mc.basalt.client.mixin;

import mc.basalt.client.BasaltClient;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(GameRenderer.class)
public class MixinGameRendererPick {
    @Redirect(method = "pick(F)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;getEntityReach()D", remap = false))
    private double basalt$entityReach(LocalPlayer player) {
        return BasaltClient.REACH_VALUE > 0 ? BasaltClient.REACH_VALUE : player.getEntityReach();
    }
}
