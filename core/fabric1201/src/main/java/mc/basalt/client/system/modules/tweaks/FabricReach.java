package mc.basalt.client.system.modules.tweaks;

import net.minecraft.world.entity.player.Player;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Vanilla 1.20.1 reach defaults shared by compatibility sources and the pick mixin. */
public final class FabricReach {
    private FabricReach() { }

    public static double blockReach(Player player) {
        return blockReach(player, player.isCreative() ? 5.0 : 4.5);
    }

    public static double blockReach(Player player, double vanilla) {
        return TweakInput.reach("BlockReachOverride", vanilla);
    }

    public static double entityReach(Player player) {
        return TweakInput.reach("EntityReachOverride", player.isCreative() ? 6.0 : 3.0);
    }

    public static boolean canReach(Player player, BlockPos position) {
        double reach = blockReach(player);
        return player.getEyePosition().distanceToSqr(Vec3.atCenterOf(position)) <= reach * reach;
    }

    public static boolean canReach(Player player, Entity entity) {
        double reach = entityReach(player);
        return player.getEyePosition().distanceToSqr(entity.getBoundingBox().getCenter()) <= reach * reach;
    }
}
