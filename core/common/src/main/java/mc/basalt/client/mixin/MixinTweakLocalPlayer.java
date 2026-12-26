package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public class MixinTweakLocalPlayer {
    @Shadow protected int sprintTriggerTime;
    @Inject(method = "aiStep", at = @At("HEAD"))
    private void basalt$tweakDoubleTap(CallbackInfo ci) {
        if (TweakModule.enabled("DisableDoubleTapSprint")) sprintTriggerTime = 0;
    }
    @Redirect(method = "handleConfusionTransitionEffect", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;setScreen(Lnet/minecraft/client/gui/screens/Screen;)V"))
    private void basalt$tweakPortalScreen(Minecraft client, net.minecraft.client.gui.screens.Screen screen) {
        if (!TweakModule.enabled("DisablePortalGuiClosing")) client.setScreen(screen);
    }
}
