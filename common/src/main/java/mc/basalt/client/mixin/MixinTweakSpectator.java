package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import net.minecraft.client.gui.spectator.SpectatorMenuItem;
import net.minecraft.client.gui.spectator.PlayerMenuItem;
import net.minecraft.client.gui.spectator.categories.TeleportToPlayerMenuCategory;
import net.minecraft.client.multiplayer.PlayerInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

@Mixin(TeleportToPlayerMenuCategory.class)
public class MixinTweakSpectator {
    @Unique private List<SpectatorMenuItem> basalt$allPlayers = List.of();

    @Inject(method = "<init>(Ljava/util/Collection;)V", at = @At("RETURN"))
    private void basalt$collectSpectators(Collection<PlayerInfo> players, CallbackInfo ci) {
        basalt$allPlayers = players.stream().sorted(Comparator.comparing(player -> player.getProfile().getId()))
                .map(player -> (SpectatorMenuItem) new PlayerMenuItem(player.getProfile())).toList();
    }

    @Inject(method = "getItems", at = @At("HEAD"), cancellable = true)
    private void basalt$includeSpectators(CallbackInfoReturnable<List<SpectatorMenuItem>> cir) {
        if (TweakModule.enabled("SpectatorTeleport")) cir.setReturnValue(basalt$allPlayers);
    }
}
