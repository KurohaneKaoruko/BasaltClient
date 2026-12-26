package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

@Mixin(ClientSuggestionProvider.class)
public class MixinTweakCoordinates {
    @Inject(method = "getRelevantCoordinates", at = @At("HEAD"), cancellable = true)
    private void basalt$blockCoordinates(CallbackInfoReturnable<Collection<SharedSuggestionProvider.TextCoordinates>> cir) {
        Minecraft client = Minecraft.getInstance();
        if (!TweakModule.enabled("TabCompleteCoordinate") || client.player == null
                || client.hitResult != null && client.hitResult.getType() != HitResult.Type.MISS) return;
        var pos = client.player.blockPosition();
        cir.setReturnValue(List.of(new SharedSuggestionProvider.TextCoordinates(Integer.toString(pos.getX()), Integer.toString(pos.getY()), Integer.toString(pos.getZ()))));
    }

    @Inject(method = "getAbsoluteCoordinates", at = @At("HEAD"), cancellable = true)
    private void basalt$preciseCoordinates(CallbackInfoReturnable<Collection<SharedSuggestionProvider.TextCoordinates>> cir) {
        Minecraft client = Minecraft.getInstance();
        if (!TweakModule.enabled("TabCompleteCoordinate") || client.player == null
                || client.hitResult != null && client.hitResult.getType() != HitResult.Type.MISS) return;
        cir.setReturnValue(List.of(new SharedSuggestionProvider.TextCoordinates(String.format(Locale.ROOT, "%.2f", client.player.getX()),
                String.format(Locale.ROOT, "%.2f", client.player.getY()), String.format(Locale.ROOT, "%.2f", client.player.getZ()))));
    }
}
