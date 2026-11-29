package mc.basalt.client.mixin;

import mc.basalt.client.event.EventBus;
import mc.basalt.client.event.events.MouseEvent;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public class MixinMouseHandler {
    // 26.3：onPress(long, int, int, int) → onButton(long, MouseButtonInfo, int action)
    @Inject(method = "onButton", at = @At("HEAD"))
    private void onPress(long window, MouseButtonInfo info, int action, CallbackInfo ci) {
        EventBus.post(new MouseEvent(info.button(), action, info.modifiers()));
    }
}
