package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import mc.basalt.client.system.modules.tweaks.TweakSign;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractSignEditScreen.class)
public class MixinTweakSign {
    @Shadow @Final private String[] messages;
    @Shadow @Final private SignBlockEntity sign;
    @Shadow @Final private boolean isFrontText;
    @Shadow private SignText text;

    @Inject(method = "init", at = @At("TAIL"))
    private void basalt$tweakPasteSign(CallbackInfo ci) {
        if (!TweakModule.enabled("SignCopy") || !TweakModule.bool("SignCopy", "Auto paste")) return;
        String[] copy = TweakSign.copied();
        if (copy == null || java.util.Arrays.stream(messages).anyMatch(line -> !line.isEmpty())) return;
        for (int i = 0; i < 4; i++) {
            messages[i] = copy[i];
            text = text.setMessage(i, Component.literal(copy[i]));
        }
        sign.setText(text, isFrontText);
    }

    @Inject(method = "removed", at = @At("HEAD"))
    private void basalt$tweakCopySign(CallbackInfo ci) {
        if (TweakModule.enabled("SignCopy")) TweakSign.remember(messages);
    }
}
