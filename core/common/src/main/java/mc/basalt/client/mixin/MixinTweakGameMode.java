package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.*;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
public abstract class MixinTweakGameMode {
    @Shadow private int destroyDelay;
    @Shadow public abstract InteractionResult useItemOn(LocalPlayer player, InteractionHand hand, BlockHitResult hit);
    @Unique private boolean basalt$usingTransformedHit;

    @Inject(method = {"startDestroyBlock", "continueDestroyBlock"}, at = @At("HEAD"), cancellable = true)
    private void basalt$tweakBreak(BlockPos pos, Direction face, CallbackInfoReturnable<Boolean> cir) {
        if (TweakModule.enabled("DisableBlockBreakCooldown")) destroyDelay = 0;
        if (!TweakPlacement.canBreak(pos, face)) cir.setReturnValue(false);
    }

    @Inject(method = {"startDestroyBlock", "continueDestroyBlock"}, at = @At("RETURN"))
    private void basalt$tweakBroke(BlockPos pos, Direction face, CallbackInfoReturnable<Boolean> cir) {
        TweakPlacement.broke(pos, face, cir.getReturnValue());
    }

    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakCanPlace(LocalPlayer player, InteractionHand hand, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir) {
        if (basalt$usingTransformedHit || !TweakRuntime.active()) return;
        BlockHitResult transformed = TweakPlacement.transform(hand, hit);
        if (!TweakPlacement.canUse(hand, transformed)) { cir.setReturnValue(InteractionResult.FAIL); return; }
        InteractionResult result = InteractionResult.FAIL;
        basalt$usingTransformedHit = true;
        try {
            TweakPlacement.before(hand);
            result = useItemOn(player, hand, TweakPlacement.protocol(transformed));
        } finally {
            basalt$usingTransformedHit = false;
            TweakPlacement.after(hand, transformed, result);
        }
        cir.setReturnValue(result);
    }

    @Inject(method = "useItem", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakUseItem(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (TweakInventory.protect(hand) || TweakInventory.preventUnstack(hand)) cir.setReturnValue(InteractionResult.FAIL);
    }

    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakAttack(Player player, Entity target, CallbackInfo ci) {
        if (!TweakPlacement.canAttack(target) || TweakInventory.protect(InteractionHand.MAIN_HAND)) { ci.cancel(); return; }
        if (target instanceof LivingEntity living) TweakInventory.weapon(living);
    }

    @Inject(method = "interact", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakHangable(Player player, Entity target, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (target instanceof HangingEntity && TweakModule.enabled("HangableBypass") && player.getItemInHand(hand).getItem() instanceof BlockItem) cir.setReturnValue(InteractionResult.PASS);
    }

    @Inject(method = "interactAt", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakHangableAt(Player player, Entity target, EntityHitResult hit, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (target instanceof HangingEntity && TweakModule.enabled("HangableBypass") && player.getItemInHand(hand).getItem() instanceof BlockItem) cir.setReturnValue(InteractionResult.PASS);
    }
}
