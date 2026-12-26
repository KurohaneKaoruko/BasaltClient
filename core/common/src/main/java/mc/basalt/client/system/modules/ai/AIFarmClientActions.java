package mc.basalt.client.system.modules.ai;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

/** Only instant-break vanilla crops. Verify both results in later world observations. */
final class AIFarmClientActions {
    private AIFarmClientActions() { }
    static String run(AIScriptTask.Config config, Vec3 origin, AIControlService.PlannedAction action,
                      ClientLevel level, LocalPlayer player, MultiPlayerGameMode mode) {
        var hit = AIFarmWorld.checkedHit(level, player, config, origin, action);
        if (hit == null) return "耕地、种子、准星或操作范围已变化。";
        if (action.type().equals("script_harvest")) {
            if (level.getBlockState(hit.getBlockPos()).getDestroyProgress(player, level, hit.getBlockPos()) < 1
                    || !mode.startDestroyBlock(hit.getBlockPos(), hit.getDirection())) return "无法安全收获该作物。";
        } else if (!mode.useItemOn(player, InteractionHand.MAIN_HAND, hit).consumesAction()) return "播种请求被拒绝。";
        player.swing(InteractionHand.MAIN_HAND);
        return "";
    }
}
