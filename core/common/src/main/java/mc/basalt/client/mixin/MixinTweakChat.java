package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakDisplay;
import mc.basalt.client.system.modules.tweaks.TweakModule;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(ChatComponent.class)
public class MixinTweakChat {
    @ModifyVariable(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/GuiMessageTag;)V",
            at = @At("HEAD"), argsOnly = true)
    private Component basalt$tweakTimestamp(Component message) { return TweakDisplay.timestamp(message); }

    @ModifyArg(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;fill(IIIII)V"), index = 4)
    private int basalt$tweakChatColor(int original) {
        if (!TweakModule.enabled("ChatBackground")) return original;
        return TweakModule.integer("ChatBackground", "Alpha") << 24 | TweakModule.integer("ChatBackground", "Red") << 16
                | TweakModule.integer("ChatBackground", "Green") << 8 | TweakModule.integer("ChatBackground", "Blue");
    }
}
