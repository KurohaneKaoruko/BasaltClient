package mc.basalt.client.mixin;

import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.Minecraft;
import mc.basalt.client.system.modules.ai.AIControl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Allows background AI input without changing the game's window-focus behavior. */
@Mixin(GameRenderer.class)
public class MixinGameRenderer {
    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Minecraft;isWindowActive()Z"))
    private boolean basalt$allowBackgroundAi(Minecraft client) {
        return AIControl.isMouseDetached() || client.isWindowActive();
    }
}
