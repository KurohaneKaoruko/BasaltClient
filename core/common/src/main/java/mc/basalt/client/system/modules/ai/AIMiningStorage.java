package mc.basalt.client.system.modules.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.TrappedChestBlock;

/** Only an explicitly opened, nearby ordinary storage menu may receive AI cargo. Never withdraws. */
public final class AIMiningStorage {
    private BlockPos position;
    private AbstractContainerMenu menu;
    private int before, source = -1, beforeState;

    public static boolean supply(ItemStack stack) {
        if (stack.isEmpty()) return false;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return stack.isDamageableItem() || stack.getMaxStackSize() == 1 || stack.get(DataComponents.FOOD) != null
                || id.endsWith("torch") || id.endsWith("torches") || id.contains("bucket");
    }

    public static boolean chest(Level level, BlockPos position, AIMiningSettings settings) {
        if (!settings.storage(position) || !level.hasChunkAt(position) || level.isOutsideBuildHeight(position)) return false;
        var block = level.getBlockState(position).getBlock();
        return block instanceof BarrelBlock || block instanceof ChestBlock && !(block instanceof TrappedChestBlock);
    }

    public boolean owns(Player player) { return menu != null && menu == player.containerMenu && menu instanceof ChestMenu && menu.stillValid(player); }
    public void opening(BlockPos position) { this.position = position.immutable(); menu = null; }
    public boolean accept(Level level, Player player, AIMiningSettings settings) {
        if (position == null || !chest(level, position, settings) || player.distanceToSqr(position.getX() + .5, position.getY() + .5, position.getZ() + .5) > 36
                || !(player.containerMenu instanceof ChestMenu opened) || !opened.getCarried().isEmpty() || !opened.stillValid(player)) return false;
        menu = opened; return true;
    }
    public boolean at(BlockPos target) { return position != null && position.equals(target); }
    public BlockPos position() { return position; }

    public static int cargo(Player player) {
        int result = 0;
        for (int slot = 0; slot < 36; slot++) { ItemStack stack = player.getInventory().getItem(slot); if (!supply(stack)) result += stack.getCount(); }
        return result;
    }
    public static int source(Player player) {
        for (int slot = 9; slot < 45; slot++) {
            int inventorySlot = slot < 36 ? slot : slot - 36;
            if (inventorySlot >= 36) continue;
            ItemStack stack = player.getInventory().getItem(inventorySlot);
            if (!stack.isEmpty() && !supply(stack)) return inventorySlot;
        }
        return -1;
    }

    public int menuSlot(Player player, int inventorySlot) {
        if (!owns(player) || inventorySlot < 0 || inventorySlot >= 36) return -1;
        for (int slot = 0; slot < menu.slots.size(); slot++) {
            Slot entry = menu.getSlot(slot);
            if (entry.container == player.getInventory() && entry.getContainerSlot() == inventorySlot) return slot;
        }
        return -1;
    }
    public boolean room(Player player, ItemStack stack) {
        if (!owns(player) || stack.isEmpty() || supply(stack)) return false;
        int storageSlots = ((ChestMenu) menu).getRowCount() * 9;
        for (int i = 0; i < storageSlots; i++) {
            Slot slot = menu.getSlot(i);
            if (slot.container == player.getInventory() || !slot.mayPlace(stack)) continue;
            ItemStack target = slot.getItem();
            if (target.isEmpty() || ItemStack.matches(target.copyWithCount(1), stack.copyWithCount(1)) && target.getCount() < slot.getMaxStackSize(stack)) return true;
        }
        return false;
    }
    public int begin(Player player, int inventorySlot) {
        int slot = menuSlot(player, inventorySlot);
        if (slot < 0 || !menu.getCarried().isEmpty() || !menu.getSlot(slot).mayPickup(player)
                || !room(player, player.getInventory().getItem(inventorySlot))) return -1;
        source = inventorySlot; before = player.getInventory().getItem(source).getCount(); beforeState = menu.getStateId(); return slot;
    }
    public boolean transferred(Player player) {
        return owns(player) && source >= 0 && menu.getCarried().isEmpty() && player.getInventory().getItem(source).getCount() < before;
    }
    public boolean acknowledged(Player player) { return transferred(player) && menu.getStateId() != beforeState; }
    public void clear() { position = null; menu = null; source = -1; before = 0; }
}
