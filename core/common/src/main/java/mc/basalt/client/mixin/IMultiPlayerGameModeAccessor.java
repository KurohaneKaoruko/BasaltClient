package mc.basalt.client.mixin;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(MultiPlayerGameMode.class)
public interface IMultiPlayerGameModeAccessor {
    @Invoker("ensureHasSentCarriedItem")
    void basalt$syncSelectedSlot();

    @Accessor("destroyBlockPos")
    BlockPos basalt$destroyBlockPos();
}
