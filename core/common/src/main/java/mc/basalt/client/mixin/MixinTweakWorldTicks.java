package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakWorld;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.function.Consumer;

@Mixin(Level.class)
public class MixinTweakWorldTicks {
    @Inject(method = "tickBlockEntities", at = @At("HEAD"), cancellable = true)
    private void basalt$blockEntityTicks(CallbackInfo ci) {
        if (!((Level) (Object) this).isClientSide && TweakWorld.local("DisableBlockEntityTicking")) ci.cancel();
    }

    @Inject(method = "guardEntityTick", at = @At("HEAD"), cancellable = true)
    private <T extends Entity> void basalt$serverEntityTicks(Consumer<T> consumer, T entity, CallbackInfo ci) {
        if (!entity.level().isClientSide && !(entity instanceof Player) && TweakWorld.local("DisableEntityTicking")) ci.cancel();
    }

}
