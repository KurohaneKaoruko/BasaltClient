package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public class MixinTweakHud {
    @Redirect(method = "renderCrosshair", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/DebugScreenOverlay;showDebugScreen()Z"))
    private boolean basalt$tweakDebugCursor(net.minecraft.client.gui.components.DebugScreenOverlay overlay) {
        return TweakModule.enabled("F3Cursor") || overlay.showDebugScreen();
    }
    @Inject(method = "renderEffects", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakEffects(CallbackInfo ci) { if (TweakModule.enabled("DisableStatusEffectHud")) ci.cancel(); }

    @Inject(method = "renderScoreboardSidebar(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakSidebar(CallbackInfo ci) { if (TweakModule.enabled("DisableScoreboard")) ci.cancel(); }

    @Inject(method = "renderTabList", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakTab(GuiGraphics graphics, DeltaTracker delta, CallbackInfo ci) {
        Minecraft client = Minecraft.getInstance();
        if (TweakModule.enabled("PlayerListAlways") && client.player != null) {
            client.gui.getTabList().setVisible(true);
            var board = client.level.getScoreboard();
            client.gui.getTabList().render(graphics, graphics.guiWidth(), board, board.getDisplayObjective(net.minecraft.world.scores.DisplaySlot.LIST));
            ci.cancel();
        }
    }
}
