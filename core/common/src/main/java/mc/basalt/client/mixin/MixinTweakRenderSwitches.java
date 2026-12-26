package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.client.renderer.blockentity.SpawnerRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BossHealthOverlay.class)
public class MixinTweakRenderSwitches {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakSkipRender(CallbackInfo ci) {
        if (TweakModule.enabled("DisableBossBar")) ci.cancel();
    }
}
