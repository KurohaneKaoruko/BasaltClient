package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.InfestedBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CreativeModeInventoryScreen.class)
public class MixinTweakCreative {
    @Shadow private float scrollOffs;

    @Inject(method = {"refreshSearchResults", "selectTab"}, at = @At("RETURN"))
    private void basalt$hideInfestedBlocks(CallbackInfo ci) {
        if (!TweakModule.enabled("DisableCreativeInfestedBlocks")) return;
        var menu = ((CreativeModeInventoryScreen) (Object) this).getMenu();
        if (menu.items.removeIf(stack -> stack.getItem() instanceof BlockItem item && item.getBlock() instanceof InfestedBlock))
            menu.scrollTo(scrollOffs);
    }
}
