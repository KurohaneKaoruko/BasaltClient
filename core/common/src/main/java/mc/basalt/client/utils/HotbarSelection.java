package mc.basalt.client.utils;

import mc.basalt.client.mixin.IMultiPlayerGameModeAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.state.BlockState;

/** 按实际用途评估快捷栏；评分不临时切换物品，也不修改玩家属性。 */
public final class HotbarSelection {
    private static final double EPSILON = 1.0E-6;

    private HotbarSelection() {
    }

    public static int bestTool(Player player, BlockState state) {
        AttributeInstance efficiency = withoutHeldItem(player, Attributes.MINING_EFFICIENCY);
        AttributeInstance breakSpeed = withoutHeldItem(player, Attributes.BLOCK_BREAK_SPEED);
        AttributeInstance submerged = withoutHeldItem(player, Attributes.SUBMERGED_MINING_SPEED);
        int selected = player.getInventory().selected;
        int best = selected;
        ItemStack current = player.getInventory().getItem(selected);
        boolean bestDrops = canHarvest(current, state);
        double bestSpeed = miningSpeed(current, state, efficiency, breakSpeed, submerged, player.isEyeInFluid(FluidTags.WATER));
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.isEmpty()) continue;
            boolean drops = canHarvest(stack, state);
            double speed = miningSpeed(stack, state, efficiency, breakSpeed, submerged, player.isEyeInFluid(FluidTags.WATER));
            if (drops && !bestDrops || drops == bestDrops && speed > bestSpeed + EPSILON) {
                best = slot;
                bestDrops = drops;
                bestSpeed = speed;
            }
        }
        return best;
    }

    public static boolean canHarvest(ItemStack stack, BlockState state) {
        return !state.requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(state);
    }

    private static double miningSpeed(ItemStack stack, BlockState state, AttributeInstance efficiency,
                                      AttributeInstance breakSpeed, AttributeInstance submerged, boolean underwater) {
        double speed = stack.getDestroySpeed(state);
        if (speed > 1) speed += withItem(efficiency, stack);
        speed *= withItem(breakSpeed, stack);
        if (underwater) speed *= withItem(submerged, stack);
        // 方块硬度、急迫、挖掘疲劳和离地惩罚对同一目标的所有候选相同，不影响排序。
        return speed / (canHarvest(stack, state) ? 30 : 100);
    }

    public static int bestWeapon(Player player, LivingEntity target, String restriction, boolean breakShield, boolean singleHit) {
        AttributeInstance damage = withoutHeldItem(player, Attributes.ATTACK_DAMAGE);
        AttributeInstance speed = withoutHeldItem(player, Attributes.ATTACK_SPEED);
        int selected = player.getInventory().selected;
        int best = -1;
        boolean bestAxe = false;
        double bestScore = -1;
        // 同分保留当前武器，避免按快捷栏顺序来回切换。
        for (int index = 0; index < 10; index++) {
            int slot = index == 0 ? selected : index - 1;
            if (index != 0 && slot == selected) continue;
            ItemStack stack = player.getInventory().getItem(slot);
            if (!isWeapon(stack, restriction)) continue;
            boolean axe = breakShield && stack.getItem() instanceof AxeItem;
            double attackDamage = withItem(damage, stack) + enchantmentDamage(stack, target);
            attackDamage += stack.getItem().getAttackDamageBonus(target, (float) attackDamage, player.damageSources().playerAttack(player));
            double score = singleHit ? attackDamage : attackDamage * Math.min(20, withItem(speed, stack));
            if (best == -1 || axe && !bestAxe || axe == bestAxe && score > bestScore + EPSILON) {
                best = slot;
                bestAxe = axe;
                bestScore = score;
            }
        }
        return best;
    }

    public static boolean isWeapon(ItemStack stack, String restriction) {
        if (stack.isEmpty()) return false;
        if (restriction.equals("仅剑")) return stack.getItem() instanceof SwordItem;
        if (restriction.equals("仅斧")) return stack.getItem() instanceof AxeItem;
        boolean[] damaging = {false};
        stack.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.equals(Attributes.ATTACK_DAMAGE) && modifier.amount() > 0) damaging[0] = true;
        });
        return damaging[0];
    }

    public static double enchantmentDamage(ItemStack stack, LivingEntity target) {
        int sharpness = enchantmentLevel(stack, Enchantments.SHARPNESS);
        double damage = sharpness == 0 ? 0 : 0.5 * sharpness + 0.5;
        if (target.getType().is(EntityTypeTags.SENSITIVE_TO_SMITE)) damage += 2.5 * enchantmentLevel(stack, Enchantments.SMITE);
        if (target.getType().is(EntityTypeTags.SENSITIVE_TO_BANE_OF_ARTHROPODS)) damage += 2.5 * enchantmentLevel(stack, Enchantments.BANE_OF_ARTHROPODS);
        if (target.getType().is(EntityTypeTags.SENSITIVE_TO_IMPALING)) damage += 2.5 * enchantmentLevel(stack, Enchantments.IMPALING);
        return damage;
    }

    private static int enchantmentLevel(ItemStack stack, ResourceKey<Enchantment> enchantment) {
        for (var entry : stack.getEnchantments().entrySet()) {
            if (entry.getKey().is(enchantment)) return entry.getIntValue();
        }
        return 0;
    }

    private static AttributeInstance withoutHeldItem(Player player, Holder<Attribute> attribute) {
        AttributeInstance result = new AttributeInstance(attribute, ignored -> { });
        AttributeInstance current = player.getAttribute(attribute);
        if (current != null) result.replaceFrom(current);
        // tick 开头切换过栏位时，属性可能仍来自上一把工具；候选栏位的 modifier id 一并移除。
        for (int slot = 0; slot < 9; slot++) {
            player.getInventory().getItem(slot).forEachModifier(EquipmentSlot.MAINHAND, (type, modifier) -> {
                if (type.equals(attribute)) result.removeModifier(modifier.id());
            });
        }
        return result;
    }

    public static double withItem(AttributeInstance unequipped, ItemStack stack) {
        AttributeInstance result = new AttributeInstance(unequipped.getAttribute(), ignored -> { });
        result.replaceFrom(unequipped);
        stack.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.equals(result.getAttribute())) result.addOrUpdateTransientModifier(modifier);
        });
        return result.getValue();
    }

    public static void selectSlot(Minecraft minecraft, int slot) {
        if (slot < 0 || slot >= 9 || minecraft.player == null || minecraft.gameMode == null
                || minecraft.player.getInventory().selected == slot) return;
        minecraft.player.getInventory().selected = slot;
        ((IMultiPlayerGameModeAccessor) minecraft.gameMode).basalt$syncSelectedSlot();
    }
}
