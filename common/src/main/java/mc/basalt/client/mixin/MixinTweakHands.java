package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.TweakModule;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
public class MixinTweakHands {
    @Shadow private float mainHandHeight;
    @Shadow private float oMainHandHeight;
    @Shadow private float offHandHeight;
    @Shadow private float oOffHandHeight;
    @Shadow private ItemStack mainHandItem;
    @Shadow private ItemStack offHandItem;
    @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
    private void basalt$tweakOffhand(AbstractClientPlayer player, float partial, float pitch, InteractionHand hand, float swing,
                                       ItemStack stack, float equip, PoseStack pose, MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (hand == InteractionHand.OFF_HAND && TweakModule.enabled("DisableOffhandRendering")) ci.cancel();
    }
    @Inject(method = "tick", at = @At("TAIL"))
    private void basalt$tweakSwitchAnimation(CallbackInfo ci) {
        if (!TweakModule.enabled("DisableItemSwitchCooldown")) return;
        var player = net.minecraft.client.Minecraft.getInstance().player;
        if (player == null) return;
        mainHandItem = player.getMainHandItem(); offHandItem = player.getOffhandItem();
        mainHandHeight = oMainHandHeight = offHandHeight = oOffHandHeight = 1;
    }
}
