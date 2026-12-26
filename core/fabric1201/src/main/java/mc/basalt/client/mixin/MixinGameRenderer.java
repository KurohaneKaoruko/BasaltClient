package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.ai.AIControl;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(GameRenderer.class)
public class MixinGameRenderer {
    // Preserve the shared background-AI input behavior on Fabric 1.20.1.
    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Minecraft;isWindowActive()Z"))
    private boolean basalt$allowBackgroundAi(Minecraft client) {
        return AIControl.isMouseDetached() || client.isWindowActive();
    }
}
