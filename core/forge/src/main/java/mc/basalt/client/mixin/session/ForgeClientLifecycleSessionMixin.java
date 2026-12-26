package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionIsolation;
import net.minecraftforge.client.ForgeHooksClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** These events describe the visible client, not another account's network lifecycle. */
@Mixin(value = ForgeHooksClient.class, remap = false)
public abstract class ForgeClientLifecycleSessionMixin {
    @Inject(method = {"firePlayerLogin", "firePlayerLogout", "firePlayerRespawn", "onRecipesUpdated"},
            at = @At("HEAD"), cancellable = true, remap = false)
    private static void basalt$foregroundLifecycleOnly(CallbackInfo ci) {
        if (SessionIsolation.isBackgroundContext()) ci.cancel();
    }
}
