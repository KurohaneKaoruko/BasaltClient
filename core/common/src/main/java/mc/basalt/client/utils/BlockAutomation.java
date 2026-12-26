package mc.basalt.client.utils;

import mc.basalt.client.mixin.IMultiPlayerGameModeAccessor;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.combat.Killaura;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Client-thread arbitration for modules that break blocks outside vanilla's attack key. */
public final class BlockAutomation {
    private static Module owner;
    private static LocalPlayer player;
    private static ClientLevel level;
    private static BlockPos target;

    private BlockAutomation() { }

    public static boolean canUseTools(Minecraft mc) {
        return InstantItemUse.canControl(mc) && mc.player.mayBuild() && !mc.options.keyUse.isDown()
                && !Killaura.isCombatActive();
    }

    public static boolean canWork(Minecraft mc, Module module) {
        return canUseTools(mc) && !mc.options.keyAttack.isDown()
                && (!mc.gameMode.isDestroying() || owner == module && ownsTarget(mc));
    }

    private static boolean ownsTarget(Minecraft mc) {
        return target != null && mc.player == player && mc.level == level && mc.gameMode != null
                && mc.gameMode.isDestroying()
                && target.equals(((IMultiPlayerGameModeAccessor) mc.gameMode).basalt$destroyBlockPos());
    }

    public static boolean preservesBreak(Minecraft mc) {
        return owner != null && owner.isEnabled() && !mc.options.keyAttack.isDown() && ownsTarget(mc);
    }

    public static boolean mine(Minecraft mc, Module module, BlockPos pos, Direction face) {
        if (!canWork(mc, module)) return false;
        boolean result = mc.gameMode.continueDestroyBlock(pos, face);
        if (result && mc.gameMode.isDestroying()) {
            owner = module;
            player = mc.player;
            level = mc.level;
            target = pos.immutable();
        } else {
            release(mc, module);
        }
        return result;
    }

    public static void release(Minecraft mc, Module module) {
        if (owner != module) return;
        boolean stop = ownsTarget(mc);
        owner = null;
        target = null;
        player = null;
        level = null;
        if (stop) mc.gameMode.stopDestroyBlock();
    }
}
