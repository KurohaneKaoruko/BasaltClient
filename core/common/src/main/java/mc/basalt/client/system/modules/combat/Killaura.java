package mc.basalt.client.system.modules.combat;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.event.events.PacketEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.ai.AIAccounts;
import mc.basalt.client.system.config.FriendManager;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.utils.HotbarSelection;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.animal.horse.Llama;
import net.minecraft.world.entity.animal.goat.Goat;
import net.minecraft.world.entity.animal.Panda;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;

public class Killaura extends Module {
    private final ModeSetting rotation = new ModeSetting("旋转模式", "始终", "始终", "攻击时", "关闭");
    private final ModeSetting priority = new ModeSetting("目标优先", "最近", "最近", "最低血量", "最近视角", "最远");
    private final ModeSetting weapon = new ModeSetting("武器限制", "全部", "全部", "仅剑", "仅斧");
    private final ModeSetting weaponPriority = new ModeSetting("武器优先", "持续伤害", "持续伤害", "单次伤害");
    private final ModeSetting shieldMode = new ModeSetting("盾牌处理", "忽略", "忽略", "破坏", "无");

    private final DoubleSetting range = new DoubleSetting("距离", 4.5, 1.0, 6.0, 0.1);
    private final DoubleSetting wallsRange = new DoubleSetting("穿墙距离", 3.5, 0.0, 6.0, 0.1);
    private final DoubleSetting fov = new DoubleSetting("视野角度", 360.0, 30.0, 360.0, 10.0);

    private final BooleanSetting players = new BooleanSetting("攻击玩家", false);
    private final BooleanSetting ignoreFriends = new BooleanSetting("忽略好友", true);
    private final BooleanSetting mobs = new BooleanSetting("攻击怪物", true);
    private final BooleanSetting animals = new BooleanSetting("攻击动物", false);
    private final BooleanSetting neutralMobs = new BooleanSetting("攻击中立生物", false);
    private final BooleanSetting ignoreNamed = new BooleanSetting("忽略命名实体", false);
    private final BooleanSetting ignoreTamed = new BooleanSetting("忽略驯服的", false);
    private final BooleanSetting ignorePassive = new BooleanSetting("忽略被动怪物", true);
    private final BooleanSetting onlyOnClick = new BooleanSetting("仅按住攻击键", false);
    private final BooleanSetting onlyOnLook = new BooleanSetting("仅准星命中", false);
    private final BooleanSetting autoSwitch = new BooleanSetting("自动切换武器", false);
    private final BooleanSetting swapBack = new BooleanSetting("攻击后切回", false);
    private final BooleanSetting autoDelay = new BooleanSetting("自动冷却", true);
    private final BooleanSetting customDelay = new BooleanSetting("自定义延迟", false);
    private final DoubleSetting hitDelay = new DoubleSetting("攻击间隔tick", 11.0, 0.0, 40.0, 1.0);
    private final BooleanSetting pauseOnUse = new BooleanSetting("使用物品时暂停", false);
    private final BooleanSetting pauseOnLag = new BooleanSetting("延迟时暂停", false);

    private int hitTimer;
    private int switchTimer;
    private int previousSlot = -1;
    private boolean swapped;
    private int lastAutoSlot = -1;
    private boolean engaged;
    private ClientLevel combatLevel;
    private volatile long lastPacketNanos;

    public Killaura() {
        super("Killaura", "杀戮光环", "默认跳过玩家和中立生物，始终跳过由本机 AI 控制的角色。", Category.Combat);
        addSetting(rotation); addSetting(priority); addSetting(weapon); addSetting(weaponPriority); addSetting(shieldMode);
        addSetting(range); addSetting(wallsRange); addSetting(fov);
        addSetting(players); addSetting(ignoreFriends); addSetting(mobs); addSetting(animals); addSetting(neutralMobs);
        addSetting(ignoreNamed); addSetting(ignoreTamed); addSetting(ignorePassive);
        addSetting(onlyOnClick); addSetting(onlyOnLook);
        addSetting(autoSwitch); addSetting(swapBack);
        addSetting(autoDelay); addSetting(customDelay); addSetting(hitDelay);
        addSetting(pauseOnUse); addSetting(pauseOnLag);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        previousSlot = -1;
        swapped = false;
        lastAutoSlot = -1;
        engaged = false;
        combatLevel = mc.level;
        lastPacketNanos = System.nanoTime();
        hitTimer = 0;
        switchTimer = 0;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        stopAttacking();
    }

    public static boolean isCombatActive() {
        var module = Modules.get().getByName("Killaura");
        return module instanceof Killaura aura && aura.isEnabled() && aura.engaged;
    }

    @EventHandler
    public void onPacket(PacketEvent.Receive event) {
        lastPacketNanos = System.nanoTime();
    }

    @EventHandler(priority = 100)
    public void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null || combatLevel != mc.level) {
            previousSlot = -1;
            swapped = false;
            lastAutoSlot = -1;
            engaged = false;
            combatLevel = mc.level;
            hitTimer = 0;
            switchTimer = 0;
            return;
        }
        if (mc.isPaused() || !mc.player.isAlive() || mc.player.isSpectator()) { stopAttacking(); return; }
        // 自动换武器时先让进食、拉弓和其他使用动作完成，避免抢走正在使用的物品。
        if (autoSwitch.get() && (mc.player.isUsingItem() || mc.options.keyUse.isDown())) { stopAttacking(); return; }
        if (pauseOnUse.get() && (mc.player.isUsingItem() || mc.gameMode.isDestroying())) { stopAttacking(); return; }
        if (pauseOnLag.get() && !mc.hasSingleplayerServer() && System.nanoTime() - lastPacketNanos > 1_500_000_000L) { stopAttacking(); return; }
        if (onlyOnClick.get() && !mc.options.keyAttack.isDown()) { stopAttacking(); return; }

        LivingEntity target = findTarget();
        if (target == null) { stopAttacking(); return; }

        // 自动切换武器
        if (autoSwitch.get()) {
            int weaponSlot = findWeapon(target);
            if (weaponSlot == -1) { stopAttacking(); return; }
            if (mc.player.getInventory().selected != weaponSlot) {
                if (!swapped || mc.player.getInventory().selected != lastAutoSlot) {
                    previousSlot = mc.player.getInventory().selected;
                    swapped = true;
                }
                HotbarSelection.selectSlot(mc, weaponSlot);
                lastAutoSlot = weaponSlot;
                switchTimer = 1;
            }
        }

        // 武器检查
        if (!acceptableWeapon(mc.player.getMainHandItem())) { stopAttacking(); return; }
        engaged = true;

        boolean ready = delayCheck();
        // 冷却检查每 tick 仅执行一次，避免旋转模式消耗切换延迟后立即使用旧武器属性攻击。
        if (rotation.get().equals("始终") || (rotation.get().equals("攻击时") && ready)) {
            lookAt(target);
        }

        if (ready) {
            attack(target);
        }
    }

    private LivingEntity findTarget() {
        if (onlyOnLook.get()) {
            return mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof LivingEntity living
                    && entityCheck(living) ? living : null;
        }
        LivingEntity best = null;
        double bestScore = Double.NEGATIVE_INFINITY;

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living)) continue;
            if (!entityCheck(living)) continue;

            double score = switch (priority.get()) {
                case "最近" -> -mc.player.distanceToSqr(entity);
                case "最远" -> mc.player.distanceToSqr(entity);
                case "最低血量" -> -living.getHealth();
                case "最近视角" -> -getAngleTo(entity);
                default -> -mc.player.distanceToSqr(entity);
            };

            if (score > bestScore) {
                bestScore = score;
                best = living;
            }
        }

        return best;
    }

    private boolean entityCheck(LivingEntity entity) {
        if (entity == mc.player || !entity.isAlive() || entity.isDeadOrDying() || entity.isSpectator()) return false;

        // 距离检查（使用 AABB 最近点）
        AABB box = entity.getBoundingBox();
        double distSq = mc.player.distanceToSqr(
            net.minecraft.util.Mth.clamp(mc.player.getX(), box.minX, box.maxX),
            net.minecraft.util.Mth.clamp(mc.player.getY(), box.minY, box.maxY),
            net.minecraft.util.Mth.clamp(mc.player.getZ(), box.minZ, box.maxZ));
        if (distSq > range.get() * range.get()) return false;

        // 视野角检查
        if (fov.get() < 360.0 && getAngleTo(entity) > fov.get() / 2.0) return false;

        // 类型过滤
        if (entity instanceof Player player) {
            if (!canTargetPlayer(player.getUUID())) return false;
            if (ignoreFriends.get() && FriendManager.get().isFriend(player)) return false;
            if (player.isCreative()) return false;
            if (shieldMode.get().equals("忽略") && player.isBlocking()) return false;
        } else if (entity instanceof Enemy) {
            if (!mobs.get()) return false;
        } else if (entity instanceof Animal) {
            if (!animals.get()) return false;
        } else {
            return false;
        }
        if (isNeutralMob(entity) && !neutralMobs.get()) return false;

        // 穿墙检查
        if (!canSee(entity) && mc.player.distanceToSqr(entity) > wallsRange.get() * wallsRange.get()) return false;

        // 杂项过滤
        if (ignoreNamed.get() && entity.hasCustomName()) return false;
        if (ignoreTamed.get() && (entity instanceof TamableAnimal animal && animal.isTame()
                || entity instanceof AbstractHorse horse && horse.isTamed())) return false;
        if (ignorePassive.get() && isPassiveNeutral(entity)) return false;

        return true;
    }

    boolean canTargetPlayer(java.util.UUID id) {
        return players.get() && !AIAccounts.isManaged(id);
    }

    private static boolean isNeutralMob(LivingEntity entity) {
        // 蜘蛛与洞穴蜘蛛按怪物处理；其余中立家族仍需要显式开启攻击。
        return entity instanceof NeutralMob || entity instanceof Piglin
                || entity instanceof Goat || entity instanceof Panda || entity instanceof Llama;
    }

    private boolean isPassiveNeutral(LivingEntity entity) {
        if (!isNeutralMob(entity)) return false;
        if (entity instanceof Mob mob && mob.getTarget() != null) return mob.getTarget() != mc.player;
        if (entity instanceof NeutralMob neutral && neutral.getPersistentAngerTarget() != null) {
            return !neutral.getPersistentAngerTarget().equals(mc.player.getUUID());
        }
        // AI 目标及部分怒气字段不同步到客户端，使用原版同步的攻击姿态和怒气状态。
        return !(entity instanceof Mob mob && mob.isAggressive())
                && !(entity instanceof NeutralMob neutral && neutral.isAngry())
                && !(entity instanceof EnderMan enderman && enderman.isCreepy());
    }

    private boolean canSee(LivingEntity target) {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 center = target.getBoundingBox().getCenter();
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, center,
            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.MISS;
    }

    private double getAngleTo(Entity entity) {
        Vec3 center = entity.getBoundingBox().getCenter();
        double dx = center.x - mc.player.getX();
        double dy = center.y - mc.player.getEyeY();
        double dz = center.z - mc.player.getZ();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));
        float yawDiff = Math.abs(Mth.wrapDegrees(yaw - mc.player.getYRot()));
        float pitchDiff = Math.abs(pitch - mc.player.getXRot());
        return Math.sqrt(yawDiff * yawDiff + pitchDiff * pitchDiff);
    }

    private boolean delayCheck() {
        if (switchTimer > 0) { switchTimer--; return false; }

        if (customDelay.get()) {
            if (hitTimer < hitDelay.get()) { hitTimer++; return false; }
            return true;
        }

        return !autoDelay.get() || mc.player.getAttackStrengthScale(0.5f) >= 1.0f;
    }

    private void attack(LivingEntity target) {
        if (rotation.get().equals("攻击时")) lookAt(target);
        mc.gameMode.attack(mc.player, target);
        mc.player.swing(InteractionHand.MAIN_HAND);
        hitTimer = 0;
    }

    private void stopAttacking() {
        if (swapBack.get() && swapped && previousSlot >= 0 && mc.player != null && mc.level == combatLevel
                && mc.player.getInventory().selected == lastAutoSlot) {
            HotbarSelection.selectSlot(mc, previousSlot);
        }
        swapped = false;
        previousSlot = -1;
        lastAutoSlot = -1;
        engaged = false;
        hitTimer = 0;
        switchTimer = 0;
    }

    private void lookAt(LivingEntity target) {
        Vec3 center = target.getBoundingBox().getCenter();
        double dx = center.x - mc.player.getX();
        double dy = center.y - mc.player.getEyeY();
        double dz = center.z - mc.player.getZ();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));
        mc.player.setYRot(yaw);
        mc.player.setXRot(pitch);
    }

    private int findWeapon(LivingEntity target) {
        return HotbarSelection.bestWeapon(mc.player, target, weapon.get(), shouldShieldBreak(target), weaponPriority.get().equals("单次伤害"));
    }

    private boolean shouldShieldBreak(LivingEntity target) {
        return target instanceof Player player && player.isBlocking() && shieldMode.get().equals("破坏");
    }

    private boolean acceptableWeapon(ItemStack stack) {
        if (weapon.get().equals("全部")) return true;
        if (weapon.get().equals("仅剑")) return stack.getItem() instanceof SwordItem;
        if (weapon.get().equals("仅斧")) return stack.getItem() instanceof AxeItem;
        return true;
    }
}
