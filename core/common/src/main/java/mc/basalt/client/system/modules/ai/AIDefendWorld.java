package mc.basalt.client.system.modules.ai;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.Set;

/** Observation and final attack validation share the same conservative target policy. */
final class AIDefendWorld {
    private static final Set<String> ORDINARY = Set.of("minecraft:zombie", "minecraft:zombie_villager", "minecraft:husk",
            "minecraft:skeleton", "minecraft:stray", "minecraft:spider", "minecraft:slime", "minecraft:silverfish", "minecraft:endermite");
    private AIDefendWorld() { }

    static boolean allowedType(String id) { return ORDINARY.contains(id); }
    private static boolean eligible(LivingEntity mob, Player player) {
        return mob instanceof Enemy && !(mob instanceof Player) && !mob.isAlliedTo(player) && !mob.isInvisibleTo(player)
                && mob.canBeSeenAsEnemy() && !mob.hasCustomName() && !mob.isInvulnerable()
                && allowedType(BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString());
    }
    static String danger(Level level, Player player) {
        var threats = level.getEntities(player, player.getBoundingBox().inflate(6), e -> e instanceof Enemy && e.isAlive());
        for (var threat : threats) if (!(threat instanceof LivingEntity mob) || !eligible(mob, player))
            return "附近有高危或无法安全识别的敌对生物，已停止防守。";
        if (threats.size() > 3) return "附近敌对生物过多，已停止防守。";
        return "";
    }
    private static boolean usable(ItemStack stack) {
        return !stack.isEmpty() && (stack.getItem() instanceof SwordItem || stack.getItem() instanceof AxeItem)
                && (!stack.isDamageableItem() || stack.getMaxDamage() - stack.getDamageValue() > 5);
    }
    private static int weapon(Player player) {
        if (usable(player.getMainHandItem())) return player.getInventory().selected;
        int axe = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!usable(stack)) continue;
            if (stack.getItem() instanceof SwordItem) return i;
            axe = i;
        }
        return axe;
    }
    private static boolean visible(Level level, Player player, LivingEntity mob) {
        return AIScriptWorld.rayLoaded(level, player.getEyePosition(), mob.getEyePosition()) && player.hasLineOfSight(mob);
    }
    private static boolean aimed(Player player, LivingEntity mob) {
        Vec3 eye = player.getEyePosition();
        return mob.getBoundingBox().contains(eye) || mob.getBoundingBox().clip(eye, eye.add(player.getLookAngle().scale(3))).isPresent();
    }
    private static boolean clear(Level level, Player player, LivingEntity mob) {
        // Also keep bystanders out of sword sweep range.
        return level.getEntities(player, mob.getBoundingBox().inflate(1.2, 0.5, 1.2),
                e -> e != mob && e instanceof LivingEntity && e.isAlive()).isEmpty();
    }
    static boolean canAttack(Level level, Player player, AIScriptTask.Config config, Vec3 origin,
                             AIControlService.PlannedAction action, Entity entity) {
        return config != null && config.defend() && entity instanceof LivingEntity mob && mob.isAlive()
                && action.entityId() == mob.getId() && ("enemy:" + mob.getUUID()).equals(action.itemId())
                && AIScriptWorld.within(config, origin, config.radius(), mob.position()) && eligible(mob, player)
                && usable(player.getMainHandItem()) && player.getAttackStrengthScale(0.5f) >= 1 && mob.distanceTo(player) <= 3
                && visible(level, player, mob) && aimed(player, mob) && clear(level, player, mob)
                && mob.getBoundingBox().getCenter().subtract(player.getEyePosition()).normalize().dot(player.getLookAngle()) >= 0.9;
    }
    static AIScriptTask.Sample observe(Level level, Player player, AIScriptTask.Request request) {
        var target = request.target();
        if (target != null) {
            Entity found = level.getEntity(target.entityId());
            if (found instanceof LivingEntity mob && mob instanceof Enemy && ("enemy:" + mob.getUUID()).equals(target.identity())
                    && AIScriptWorld.inside(request, mob.position())) {
                if (mob.isDeadOrDying()) return new AIScriptTask.Sample(AIScriptTask.State.DEAD, target, null, 0, "");
                if (mob.isAlive() && eligible(mob, player) && visible(level, player, mob)) {
                    var next = approach(level, player, request, mob);
                    if (next != null) return next;
                }
            }
            return new AIScriptTask.Sample(AIScriptTask.State.MISSING, target, null, 0, "");
        }
        int radius = request.config().radius();
        var mobs = level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(radius, 4, radius),
                e -> e.isAlive() && eligible(e, player) && AIScriptWorld.inside(request, e.position()));
        mobs.sort(Comparator.comparingDouble((LivingEntity e) -> e.distanceToSqr(player)).thenComparingInt(Entity::getId));
        for (var mob : mobs.subList(0, Math.min(8, mobs.size()))) {
            if (!visible(level, player, mob)) continue;
            var next = approach(level, player, request, mob);
            if (next != null) return next;
        }
        return new AIScriptTask.Sample(AIScriptTask.State.EMPTY, null, null, 0, "");
    }
    private static AIScriptTask.Sample approach(Level level, Player player, AIScriptTask.Request request, LivingEntity mob) {
        var target = new AIScriptTask.Target(mob.getBlockX(), mob.getBlockY(), mob.getBlockZ(), mob.getId(), "enemy:" + mob.getUUID());
        int slot = weapon(player);
        if (slot < 0) return AIScriptTask.Sample.blocked("快捷栏需要剩余耐久大于 5 的剑或斧。");
        if (player.getInventory().selected != slot)
            return AIScriptWorld.ready(target, AIScriptTask.action("select_hotbar", 0, 0, 0, 0, 0, 0, 0, slot), 0);
        if (mob.distanceTo(player) > 2.8 || mob.getBoundingBox().getCenter().distanceToSqr(player.getEyePosition()) > 9) {
            var path = AIScriptWorld.path(level, player, request, mob.blockPosition());
            if (path.size() < 2) return null;
            var step = path.get(Math.min(3, path.size() - 1));
            return AIScriptWorld.ready(target, AIScriptTask.action("navigate", 0, 0, 0, step.x(), step.y(), step.z(), 0, 0), 0);
        }
        if (!clear(level, player, mob)) return AIScriptTask.Sample.blocked("攻击范围内还有其他生物，已停止以免误伤。");
        if (player.getAttackStrengthScale(0.5f) < 1)
            return AIScriptWorld.ready(target, AIScriptTask.action("wait", 3, 0, 0, 0, 0, 0, 0, 0), 0);
        Vec3 direction = mob.getBoundingBox().getCenter().subtract(player.getEyePosition()).normalize();
        if (!aimed(player, mob) || direction.dot(player.getLookAngle()) < 0.9) return AIScriptWorld.ready(target, AIScriptWorld.face(player, mob.getBoundingBox().getCenter()), 0);
        return AIScriptWorld.ready(target, AIScriptTask.action("attack", 0, 0, 0, 0, 0, 0, mob.getId(), 0, target.identity()), 0);
    }
}
