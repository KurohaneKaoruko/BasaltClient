package mc.basalt.client.mixin;

import mc.basalt.client.event.EventBus;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.agent.LocalAgentService;
import mc.basalt.client.system.config.ConfigManager;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.player.AutoMine;
import mc.basalt.client.utils.BlockAutomation;
import mc.basalt.client.system.modules.player.AutoEat;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.system.modules.ai.AILocalControl;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MixinMinecraft {
    @Shadow private int missTime;
    @Shadow private int rightClickDelay;

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void basalt$useAutoEatFoodOnly(CallbackInfo ci) {
        if (!Modules.initialized()) return;
        var module = Modules.get().getByName("AutoEat");
        if (module instanceof AutoEat autoEat && autoEat.useFoodWithoutInteraction()) {
            rightClickDelay = 4;
            ci.cancel();
        }
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void basalt$preserveMining(boolean held, CallbackInfo ci) {
        if (AIControl.isMiningActive() || BlockAutomation.preservesBreak(Minecraft.getInstance())) ci.cancel();
    }

    @ModifyVariable(method = "continueAttack", at = @At("HEAD"), argsOnly = true)
    private boolean basalt$continueAutoMining(boolean attackHeld) {
        if (attackHeld || !Modules.initialized()) return attackHeld;
        var module = Modules.get().getByName("AutoMine");
        if (module instanceof AutoMine autoMine && autoMine.shouldContinueMining()) {
            // 保留未按攻击键时原本的清零行为，避免关闭菜单后的输入延迟阻止自动挖掘。
            missTime = 0;
            return true;
        }
        return false;
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void onTickPre(CallbackInfo ci) {
        AILocalControl.tick(Minecraft.getInstance());
        LocalAgentService.ensureStarted();
        EventBus.post(new TickEvent.Pre());
    }

    @Inject(method = "handleKeybinds", at = @At("HEAD"), cancellable = true)
    private void basalt$localControl(CallbackInfo ci) {
        if (AILocalControl.capture(Minecraft.getInstance())) ci.cancel();
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void onTickPost(CallbackInfo ci) {
        EventBus.post(new TickEvent.Post());
        LocalAgentService.clientTick();
        mc.basalt.client.worlddownload.WorldDownloadService.tick();
    }

    @Inject(method = "stop", at = @At("HEAD"))
    private void onStop(CallbackInfo ci) {
        mc.basalt.client.worlddownload.WorldDownloadService.shutdown();
        LocalAgentService.shutdown();
        // 退出游戏时保存配置（加载器无关）
        ConfigManager.save();
    }

    @Inject(method = "destroy", at = @At("HEAD"))
    private void onDestroy(CallbackInfo ci) {
        mc.basalt.client.worlddownload.WorldDownloadService.shutdown();
        mc.basalt.client.gui.IndependentUiScreen.closeRenderer();
        LocalAgentService.shutdown();
        // 兜底：部分退出路径不经过 stop()，destroy() 时再保存一次
        ConfigManager.save();
    }

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void basalt$saveDownloadedDimension(CallbackInfo ci) {
        mc.basalt.client.worlddownload.WorldDownloadService.beforeLevelChange();
    }

    @Inject(method = {"disconnect", "clearClientLevel"}, at = @At("HEAD"))
    private void basalt$finishDownloadedWorld(CallbackInfo ci) {
        AILocalControl.release();
        mc.basalt.client.worlddownload.WorldDownloadService.stop();
    }
}
