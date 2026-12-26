package mc.basalt.client.utils;

import mc.basalt.client.mixin.IMultiPlayerGameModeAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.state.BlockState;

/** Minecraft 1.20.1 implementation using the pre-component item and attribute APIs. */
public final class HotbarSelection {
    private static final double EPSILON = 1.0E-6;

    private HotbarSelection() {
    }

    public static int bestTool(Player player, BlockState state) {
        int selected = player.getInventory().selected;
        int best = selected;
        ItemStack current = player.getInventory().getItem(selected);
        boolean bestDrops = canHarvest(current, state);
        double bestSpeed = miningSpeed(current, state, player);
        for (int slot = 0; slot < 9; slot++) {
            ItemStack candidate = player.getInventory().getItem(slot);
            if (candidate.isEmpty()) continue;
            boolean drops = canHarvest(candidate, state);
            double speed = miningSpeed(candidate, state, player);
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

    private static double miningSpeed(ItemStack stack, BlockState state, Player player) {
        double speed = stack.getDestroySpeed(state);
        if (speed > 1) speed += EnchantmentHelper.getItemEnchantmentLevel(Enchantments.BLOCK_EFFICIENCY, stack);
        return speed / (canHarvest(stack, state) ? 30 : 100);
    }

    public static int bestWeapon(Player player, LivingEntity target, String restriction,
                                 boolean breakShield, boolean singleHit) {
        AttributeInstance damage = withoutHeldItem(player, Attributes.ATTACK_DAMAGE);
        AttributeInstance speed = withoutHeldItem(player, Attributes.ATTACK_SPEED);
        int selected = player.getInventory().selected;
        int best = -1;
        boolean bestAxe = false;
        double bestScore = -1;
        for (int index = 0; index < 10; index++) {
            int slot = index == 0 ? selected : index - 1;
            if (index != 0 && slot == selected) continue;
            ItemStack stack = player.getInventory().getItem(slot);
            if (!isWeapon(stack, restriction)) continue;
            boolean axe = breakShield && stack.getItem() instanceof AxeItem;
            double attackDamage = withItem(damage, stack) + enchantmentDamage(stack, target);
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
        var modifiers = stack.getAttributeModifiers(EquipmentSlot.MAINHAND).get(Attributes.ATTACK_DAMAGE);
        return modifiers.stream().anyMatch(modifier -> modifier.getAmount() > 0);
    }

    public static double enchantmentDamage(ItemStack stack, LivingEntity target) {
        return EnchantmentHelper.getDamageBonus(stack, target.getMobType());
    }

    private static AttributeInstance withoutHeldItem(Player player, Attribute attribute) {
        AttributeInstance result = new AttributeInstance(attribute, ignored -> { });
        AttributeInstance current = player.getAttribute(attribute);
        if (current != null) result.replaceFrom(current);
        for (int slot = 0; slot < 9; slot++) {
            player.getInventory().getItem(slot)
                    .getAttributeModifiers(EquipmentSlot.MAINHAND).get(attribute)
                    .forEach(modifier -> result.removeModifier(modifier.getId()));
        }
        return result;
    }

    public static double withItem(AttributeInstance unequipped, ItemStack stack) {
        AttributeInstance result = new AttributeInstance(unequipped.getAttribute(), ignored -> { });
        result.replaceFrom(unequipped);
        stack.getAttributeModifiers(EquipmentSlot.MAINHAND).get(unequipped.getAttribute())
                .forEach(result::addTransientModifier);
        return result.getValue();
    }

    public static void selectSlot(Minecraft minecraft, int slot) {
        if (slot < 0 || slot >= 9 || minecraft.player == null || minecraft.gameMode == null
                || minecraft.player.getInventory().selected == slot) return;
        minecraft.player.getInventory().selected = slot;
        ((IMultiPlayerGameModeAccessor) minecraft.gameMode).basalt$syncSelectedSlot();
    }
}
