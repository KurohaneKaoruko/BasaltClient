package mc.basalt.client.system.modules.player;

import net.minecraft.world.item.ItemStack;

import java.util.List;

/** Pure inventory-selection rules shared by AutoReplenish and regression checks. */
public final class AutoReplenishPolicy {
    private AutoReplenishPolicy() {
    }

    public static boolean needsRefill(ItemStack stack, int threshold) {
        return stack != null && !stack.isEmpty() && stack.isStackable()
                && stack.getCount() > 0 && stack.getCount() < stack.getMaxStackSize()
                && stack.getCount() <= Math.max(1, threshold);
    }

    /** Returns a player-inventory index, not an InventoryMenu slot. */
    public static int findSourceSlot(List<ItemStack> inventory, int targetHotbarSlot, int threshold) {
        if (inventory == null || inventory.size() < 36 || targetHotbarSlot < 0 || targetHotbarSlot >= 9) {
            return -1;
        }
        ItemStack target = inventory.get(targetHotbarSlot);
        if (!needsRefill(target, threshold)) {
            return -1;
        }

        int best = -1;
        int bestCount = 0;
        for (int index = 9; index < 36; index++) {
            ItemStack candidate = inventory.get(index);
            if (candidate.isEmpty() || !candidate.isStackable()
                    || !ItemStack.matches(candidate.copyWithCount(target.getCount()), target)) {
                continue;
            }
            if (candidate.getCount() > bestCount) {
                best = index;
                bestCount = candidate.getCount();
            }
        }
        return best;
    }
}
