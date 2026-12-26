package mc.basalt.client.mixin.session;

import mc.basalt.client.session.SessionIsolation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Optional mod: its singleton title history compares dimension object identities between ticks. */
@Pseudo
@Mixin(targets = "com.yungnickyoung.minecraft.travelerstitles.render.TitleRenderManager", remap = false)
public abstract class TravelersTitlesSessionMixin {
    @Inject(method = {"playerTick", "playerChangedDimension"}, at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void basalt$foregroundTitlesOnly(CallbackInfo ci) {
        if (SessionIsolation.isBackgroundContext()) ci.cancel();
    }
}
