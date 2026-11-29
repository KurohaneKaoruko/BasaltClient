package mc.basalt.client.mixin;

import mc.basalt.client.ui.hud.HudManager;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 26.3：Gui.render(GuiGraphics, DeltaTracker) 删除，改为提取式渲染：
 * Gui.extractRenderState 内部构造 GuiGraphicsExtractor 后调用 Hud.extractRenderState(extractor, deltaTracker)。
 * 在其 TAIL 追加本客户端 HUD 提取。
 */
@Mixin(Hud.class)
public class MixinGui {
    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void onRender(GuiGraphicsExtractor context, DeltaTracker tickCounter, CallbackInfo ci) {
        HudManager.get().render(context, tickCounter.getGameTimeDeltaPartialTick(true));
    }
}
