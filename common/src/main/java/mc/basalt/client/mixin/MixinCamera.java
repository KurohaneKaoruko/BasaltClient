package mc.basalt.client.mixin;

import mc.basalt.client.BasaltClient;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class MixinCamera {
    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    // 26.3：Camera.setup(...) 拆为 update(DeltaTracker)，末尾提取 CameraRenderState
    @Inject(method = "update(Lnet/minecraft/client/DeltaTracker;)V", at = @At("RETURN"))
    public void onUpdate(DeltaTracker deltaTracker, CallbackInfo ci) {
        if (BasaltClient.FREECAM_ENABLED) {
            this.setPosition(BasaltClient.FREECAM_X, BasaltClient.FREECAM_Y, BasaltClient.FREECAM_Z);
            this.setRotation(BasaltClient.FREECAM_YAW, BasaltClient.FREECAM_PITCH);
        }
    }
}
