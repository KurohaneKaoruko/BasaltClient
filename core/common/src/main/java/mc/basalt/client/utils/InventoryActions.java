package mc.basalt.client.utils;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

import java.util.List;

/** 使用 InventoryMenu 的槽位编号；不修改玩家当前选中的快捷栏。 */
public final class InventoryActions {
    private InventoryActions() {
    }

    public static boolean canManageInventory(Minecraft mc) {
        return mc.player != null && mc.gameMode != null && mc.screen == null
                && mc.player.isAlive() && !mc.player.isSpectator()
                && mc.player.containerMenu == mc.player.inventoryMenu
                && mc.player.inventoryMenu.getCarried().isEmpty()
                && !mc.player.isUsingItem() && !mc.options.keyUse.isDown();
    }

    public static int armorSlot(EquipmentSlot equipmentSlot) {
        return switch (equipmentSlot) {
            case FEET -> 8;
            case LEGS -> 7;
            case CHEST -> 6;
            case HEAD -> 5;
            default -> -1;
        };
    }

    public static int bestArmorSlot(List<Slot> slots, EquipmentSlot equipmentSlot) {
        int target = armorSlot(equipmentSlot);
        if (target == -1) return -1;
        ItemStack equipped = slots.get(target).getItem();
        // 鞘翅、南瓜头等由玩家主动装备的物品保持原位。
        if (!equipped.isEmpty() && !(equipped.getItem() instanceof ArmorItem)) return -1;
        double bestValue = armorValue(equipped);
        int best = -1;
        for (int source = InventoryMenu.INV_SLOT_START; source < InventoryMenu.USE_ROW_SLOT_END; source++) {
            ItemStack candidate = slots.get(source).getItem();
            if (candidate.isEmpty() || !(candidate.getItem() instanceof ArmorItem armor)
                    || armor.getEquipmentSlot() != equipmentSlot
                    || EnchantmentHelper.has(candidate, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE)) continue;
            double value = armorValue(candidate);
            if (value > bestValue) {
                bestValue = value;
                best = source;
            }
        }
        return best;
    }

    private static double armorValue(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof ArmorItem armor)) return 0;
        return armor.getDefense() * 10 + armor.getToughness();
    }

    public static boolean equipArmor(Minecraft mc, int source, EquipmentSlot equipmentSlot) {
        if (!canManageInventory(mc) || source < InventoryMenu.INV_SLOT_START
                || source >= InventoryMenu.USE_ROW_SLOT_END) return false;
        int target = armorSlot(equipmentSlot);
        if (target == -1) return false;
        InventoryMenu menu = mc.player.inventoryMenu;
        Slot from = menu.getSlot(source);
        Slot to = menu.getSlot(target);
        if (from.getItem().isEmpty() || !from.mayPickup(mc.player) || !to.mayPickup(mc.player)
                || !to.mayPlace(from.getItem()) || !from.mayPlace(to.getItem())) return false;
        // 腾出的原格接收旧护甲，背包已满时也无需丢弃或占用其他格。
        mc.gameMode.handleInventoryMouseClick(menu.containerId, source, 0, ClickType.PICKUP, mc.player);
        mc.gameMode.handleInventoryMouseClick(menu.containerId, target, 0, ClickType.PICKUP, mc.player);
        if (!menu.getCarried().isEmpty()) {
            mc.gameMode.handleInventoryMouseClick(menu.containerId, source, 0, ClickType.PICKUP, mc.player);
        }
        return true;
    }
}
