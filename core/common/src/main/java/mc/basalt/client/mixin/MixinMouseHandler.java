package mc.basalt.client.mixin;

import mc.basalt.client.event.EventBus;
import mc.basalt.client.event.events.MouseEvent;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.system.modules.ai.AILocalControl;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public class MixinMouseHandler {
    @Redirect(method = "turnPlayer(D)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    private void basalt$turnDetachedCamera(LocalPlayer player, double yaw, double pitch) {
        if (AILocalControl.turn(yaw, pitch) || AIControl.isMouseDetached()) return;
        if (!mc.basalt.client.system.modules.render.Freecam.turnCamera(yaw, pitch)) {
            player.turn(yaw, pitch);
        }
    }

    @Inject(method = "onPress", at = @At("HEAD"), cancellable = true)
    private void onPress(long window, int button, int action, int mods, CallbackInfo ci) {
        if (AIControl.handleMouseButton(window, button, action)) {
            ci.cancel();
            return;
        }
        EventBus.post(new MouseEvent(button, action, mods));
    }

    @Inject(method = "grabMouse", at = @At("HEAD"), cancellable = true)
    private void basalt$keepCursorFree(CallbackInfo ci) {
        if (AIControl.isMouseDetached()) ci.cancel();
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void basalt$ignoreDetachedScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (AILocalControl.scroll(vertical) || AIControl.isMouseDetached() && Minecraft.getInstance().screen == null) ci.cancel();
    }
}
