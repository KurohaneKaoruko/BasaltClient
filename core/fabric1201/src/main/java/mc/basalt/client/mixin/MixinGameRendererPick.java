package mc.basalt.client.mixin;

import mc.basalt.client.system.modules.tweaks.FabricReach;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.function.Predicate;

/** Applies configurable vanilla-bounded reach to the 1.20.1 hit scan. */
@Mixin(GameRenderer.class)
public abstract class MixinGameRendererPick {
    @ModifyArg(method = "pick(F)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;pick(DFZ)Lnet/minecraft/world/phys/HitResult;"), index = 0)
    private double basalt$blockReach(double vanilla) {
        var player = Minecraft.getInstance().player;
        return player == null ? vanilla : FabricReach.blockReach(player, vanilla);
    }

    @Redirect(method = "pick(F)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/projectile/ProjectileUtil;getEntityHitResult(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;D)Lnet/minecraft/world/phys/EntityHitResult;"))
    private EntityHitResult basalt$entityReach(Entity entity, Vec3 start, Vec3 end, AABB bounds,
                                               Predicate<Entity> filter, double ignoredVanillaDistance) {
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return ProjectileUtil.getEntityHitResult(entity, start, end, bounds, filter, ignoredVanillaDistance);
        }
        double reach = FabricReach.entityReach(player);
        Vec3 direction = entity.getViewVector(1.0F);
        return ProjectileUtil.getEntityHitResult(entity, start, start.add(direction.scale(reach)),
                entity.getBoundingBox().expandTowards(direction.scale(reach)).inflate(1.0), filter, reach * reach);
    }

    @ModifyConstant(method = "pick(F)V", constant = @org.spongepowered.asm.mixin.injection.Constant(doubleValue = 9.0))
    private double basalt$creativeReachLimit(double vanilla) {
        var player = Minecraft.getInstance().player;
        if (player == null) return vanilla;
        double reach = FabricReach.entityReach(player);
        return reach * reach;
    }
}
