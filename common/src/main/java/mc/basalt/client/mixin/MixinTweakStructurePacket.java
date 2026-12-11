package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import mc.basalt.client.system.modules.tweaks.TweakWorld;
import net.minecraft.network.protocol.game.ServerboundSetStructureBlockPacket;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ServerboundSetStructureBlockPacket.class)
public class MixinTweakStructurePacket {
    @Redirect(method = "<init>(Lnet/minecraft/network/FriendlyByteBuf;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;clamp(III)I"))
    private int basalt$decodeLocalStructureSize(int value, int min, int max) {
        if (max != 48 || !TweakWorld.local("StructureBlockLimit")) return Mth.clamp(value, min, max);
        int limit = TweakModule.integer("StructureBlockLimit", "Size");
        // Preserve vanilla packet bytes; sizes use the unsigned byte range, offsets stay signed.
        return min == 0 ? Mth.clamp(value & 255, 0, limit) : Mth.clamp(value, -limit, limit);
    }
}
