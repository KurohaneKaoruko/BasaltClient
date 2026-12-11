package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakDisplay;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
public class MixinTweakEntityRender {
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakEntityRender(Entity entity, Frustum frustum, double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        if (TweakDisplay.hide(entity)) cir.setReturnValue(false);
    }
}
