package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.misc.Invincibility;
import mc.basalt.client.system.modules.misc.InvincibilityPolicy;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
public abstract class MixinInvincibilityPlayer {
    @Unique private InvincibilityPolicy basalt$previousHealth = InvincibilityPolicy.DISABLED;

    @Inject(method = "tick", at = @At("TAIL"))
    private void basalt$syncHealth(CallbackInfo ci) {
        basalt$previousHealth = Invincibility.syncHealth((ServerPlayer) (Object) this, basalt$previousHealth);
    }
}
