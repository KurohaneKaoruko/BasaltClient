package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EffectRenderingInventoryScreen.class)
public class MixinTweakInventoryEffects {
    @Inject(method = "renderEffects", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakInventoryEffects(CallbackInfo ci) { if (TweakModule.enabled("DisableInventoryEffects")) ci.cancel(); }
}
