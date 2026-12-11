package mc.basalt.client.mixin;

import mc.basalt.client.ui.hud.HudManager;
import mc.basalt.client.system.modules.ai.AIControl;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public class MixinGui {
    @Inject(method = "render", at = @At("TAIL"))
    private void onRender(GuiGraphics context, DeltaTracker tickCounter, CallbackInfo ci) {
        HudManager.get().render(context, tickCounter.getGameTimeDeltaPartialTick(true));
        AIControl.renderOverlay(context);
        mc.basalt.client.system.modules.tweaks.TweakDisplay.overlay(context);
    }
}
