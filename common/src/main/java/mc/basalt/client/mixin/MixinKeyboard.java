package mc.basalt.client.mixin;

import mc.basalt.client.event.EventBus;
import mc.basalt.client.event.events.KeyEvent;
import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public class MixinKeyboard {
    // 26.3：keyPress(long window, int action, KeyEvent event)；key()=scancode、keycode()=GLFW 键码
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void onKey(long window, int action, net.minecraft.client.input.KeyEvent event, CallbackInfo ci) {
        KeyEvent ev = new KeyEvent(event.keycode(), event.key(), action, event.modifiers());
        EventBus.post(ev);
        if (ev.isCancelled()) {
            ci.cancel();
        }
    }
}
