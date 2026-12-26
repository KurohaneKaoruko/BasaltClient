package mc.basalt.client.mixin;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.utils.FreecamMovement;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class MixinCamera {
    @Shadow
    private boolean detached;

    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Inject(method = "setup", at = @At("TAIL"))
    public void onUpdate(BlockGetter area, Entity focusedEntity, boolean thirdPerson, boolean inverseView,
            float tickDelta, CallbackInfo ci) {
        if (BasaltClient.FREECAM_ENABLED) {
            this.detached = true;
            this.setPosition(
                    FreecamMovement.interpolate(BasaltClient.FREECAM_PREVIOUS_X, BasaltClient.FREECAM_X, tickDelta),
                    FreecamMovement.interpolate(BasaltClient.FREECAM_PREVIOUS_Y, BasaltClient.FREECAM_Y, tickDelta),
                    FreecamMovement.interpolate(BasaltClient.FREECAM_PREVIOUS_Z, BasaltClient.FREECAM_Z, tickDelta));
            this.setRotation(BasaltClient.FREECAM_YAW, BasaltClient.FREECAM_PITCH);
        }
    }
}
