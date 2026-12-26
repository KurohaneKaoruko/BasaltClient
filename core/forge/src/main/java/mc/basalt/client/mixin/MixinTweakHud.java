package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The 1.20.1 HUD keeps the debug flag and tab-list pass in different locations. */
@Mixin(Gui.class)
public class MixinTweakHud {
    @Redirect(method = "renderCrosshair", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Options;renderDebug:Z"))
    private boolean basalt$tweakDebugCursor(Options options) {
        return TweakModule.enabled("F3Cursor") || options.renderDebug;
    }

    @Inject(method = "renderEffects", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakEffects(CallbackInfo ci) {
        if (TweakModule.enabled("DisableStatusEffectHud")) ci.cancel();
    }

    @Inject(method = "displayScoreboardSidebar", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakSidebar(CallbackInfo ci) {
        if (TweakModule.enabled("DisableScoreboard")) ci.cancel();
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;setVisible(Z)V", ordinal = 0, shift = At.Shift.AFTER))
    private void basalt$tweakTab(GuiGraphics graphics, float delta, CallbackInfo ci) {
        Minecraft client = Minecraft.getInstance();
        if (!TweakModule.enabled("PlayerListAlways") || client.player == null || client.level == null) return;
        client.gui.getTabList().setVisible(true);
        var board = client.level.getScoreboard();
        client.gui.getTabList().render(graphics, graphics.guiWidth(), board, board.getDisplayObjective(0));
    }
}
