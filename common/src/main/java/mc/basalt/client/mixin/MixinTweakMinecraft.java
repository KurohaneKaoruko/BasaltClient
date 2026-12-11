package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.*;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MixinTweakMinecraft {
    @Shadow private int rightClickDelay;
    @Shadow private int missTime;
    @Shadow protected abstract boolean startAttack();
    @Shadow protected abstract void startUseItem();

    @ModifyVariable(method = "continueAttack", at = @At("HEAD"), argsOnly = true)
    private boolean basalt$tweakHoldAttack(boolean held) {
        boolean result = TweakInput.attackHeld(held);
        if (result && !held) missTime = 0;
        return result;
    }

    @Inject(method = "handleKeybinds", at = @At("TAIL"))
    private void basalt$tweakClicks(CallbackInfo ci) {
        int attack = TweakInput.attacks();
        for (int i = 0; i < attack; i++) { missTime = 0; startAttack(); }
        int use = TweakInput.uses();
        if (TweakRuntime.active() && TweakModule.enabled("FastBlockPlacement") && Minecraft.getInstance().options.keyUse.isDown()
                && Minecraft.getInstance().player.getMainHandItem().getItem() instanceof net.minecraft.world.item.BlockItem) {
            use = Math.max(use, TweakModule.integer("FastBlockPlacement", "Count"));
        }
        for (int i = 0; i < use; i++) { rightClickDelay = 0; startUseItem(); }
    }
}
