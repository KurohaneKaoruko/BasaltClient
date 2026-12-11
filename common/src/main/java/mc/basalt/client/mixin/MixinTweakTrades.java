package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakWorld;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MerchantOffer.class)
public class MixinTweakTrades {
    @Shadow private int uses;
    @Shadow @Final private int maxUses;

    @Inject(method = "increaseUses", at = @At("RETURN"))
    private void basalt$keepTradeAvailable(CallbackInfo ci) {
        if (TweakWorld.local("DisableVillagerTradeLocking")) uses = Math.min(uses, Math.max(0, maxUses - 1));
    }
}
