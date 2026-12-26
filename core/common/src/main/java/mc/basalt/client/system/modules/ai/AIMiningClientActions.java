package mc.basalt.client.system.modules.ai;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Native packets only. Call while the specific background account's Minecraft context is bound. */
public final class AIMiningClientActions {
    private AIMiningClientActions() { }

    public static String run(AIScriptTask.Config config, AIControlService.PlannedAction action, int elapsed,
                              ClientLevel level, LocalPlayer player, MultiPlayerGameMode gameMode, AIMiningStorage storage) {
        BlockPos at = new BlockPos(action.targetX(), action.targetY(), action.targetZ());
        if (config == null || !config.expedition() || !AIMiningStorage.chest(level, at, config.settings())
                || player.position().distanceToSqr(Vec3.atCenterOf(at)) > 36) return "存储动作不在已授权基地箱子范围";
        if (action.type().equals("script_close")) {
            if (storage.owns(player)) player.closeContainer(); storage.clear(); return "";
        }
        if (action.type().equals("script_open")) {
            if (elapsed == 1) {
                Vec3 eye = player.getEyePosition();
                var hit = level.clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(4.5)),
                        ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
                if (player.containerMenu != player.inventoryMenu || hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(at)) return "箱子不在视线内或已有其他容器";
                storage.opening(at); gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
            }
            if (storage.accept(level, player, config.settings())) return "";
            return elapsed > 80 ? "服务器未打开箱子或权限不足" : null;
        }
        if (!storage.owns(player) || !storage.at(at)) return "存储菜单已改变";
        if (elapsed == 1) {
            int slot = storage.begin(player, action.sourceSlot());
            if (slot < 0) return "箱子已满或物品不可存入";
            // This background menu has no visual prediction to preserve. Leave inventory unchanged
            // locally so the server sends real slot/state updates, rather than treating our own
            // predicted QUICK_MOVE as confirmation (matching predictions need no correction packet).
            player.connection.send(new ServerboundContainerClickPacket(player.containerMenu.containerId,
                    player.containerMenu.getStateId(), slot, 0, ClickType.QUICK_MOVE,
                    player.containerMenu.getCarried().copy(), new Int2ObjectOpenHashMap<>()));
        }
        if (elapsed < 5) return null;
        if (storage.acknowledged(player)) return "";
        return elapsed > 80 ? "未确认存入结果；不会重复点击" : null;
    }
}
