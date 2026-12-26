package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakItemData;
import mc.basalt.client.system.modules.tweaks.TweakModule;
import mc.basalt.client.system.modules.tweaks.TweakWorld;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemStack.class)
public class MixinTweakShulkerStack {
    @Inject(method = "getMaxStackSize", at = @At("RETURN"), cancellable = true)
    private void basalt$emptyShulkerStack(CallbackInfoReturnable<Integer> cir) {
        ItemStack stack = (ItemStack) (Object) this;
        if (TweakWorld.local("ShulkerStacking") && stack.getItem() instanceof BlockItem block && block.getBlock() instanceof ShulkerBoxBlock
                && TweakItemData.emptyShulker(stack)) cir.setReturnValue(TweakModule.integer("ShulkerStacking", "Size"));
    }
}
