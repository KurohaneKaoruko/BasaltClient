package mc.basalt.client.mixin;

import mc.basalt.client.BasaltClient;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * NoSlow：物品使用时的移动减速 → 不减速。
 * 26.3：0.2f 硬编码常量已删除，减速改为数据组件 UseEffects.speedMultiplier() 驱动，
 * 钩住 itemUseSpeedMultiplier() 直接返回 1.0。
 */
@Mixin(LocalPlayer.class)
public class MixinLocalPlayer {
    @Inject(method = "itemUseSpeedMultiplier()F", at = @At("RETURN"), cancellable = true)
    private void modifySlowdown(CallbackInfoReturnable<Float> cir) {
        if (BasaltClient.NOSLOW_ENABLED) {
            cir.setReturnValue(1.0f);
        }
    }
}
