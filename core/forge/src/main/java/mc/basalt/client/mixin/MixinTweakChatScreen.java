package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakDisplay;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.components.EditBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChatScreen.class)
public class MixinTweakChatScreen {
    @Shadow protected EditBox input;
    @Shadow private String initial;
    @Unique private boolean basalt$sent;

    @Inject(method = "init", at = @At("TAIL"))
    private void basalt$tweakDraft(CallbackInfo ci) {
        if (initial.isEmpty() && !TweakDisplay.draft().isEmpty()) input.setValue(TweakDisplay.draft());
    }

    @Inject(method = "handleChatInput", at = @At("RETURN"))
    private void basalt$tweakSent(String value, boolean history, CallbackInfoReturnable<Boolean> cir) {
        basalt$sent = cir.getReturnValue();
    }

    @Inject(method = "removed", at = @At("HEAD"))
    private void basalt$tweakRememberDraft(CallbackInfo ci) { TweakDisplay.draft(basalt$sent ? "" : input.getValue()); }
}
