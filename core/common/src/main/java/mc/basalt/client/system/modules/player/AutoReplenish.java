package mc.basalt.client.system.modules.player;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.utils.InventoryActions;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Refills low, non-empty hotbar stacks from the player's main inventory. */
public class AutoReplenish extends Module {
    private final DoubleSetting threshold = new DoubleSetting("补充阈值", 4.0, 1.0, 32.0, 1.0);
    private final DoubleSetting interval = new DoubleSetting("补充间隔tick", 4.0, 1.0, 20.0, 1.0);
    private int timer;

    public AutoReplenish() {
        super("AutoReplenish", "自动补充", "快捷栏物品数量较低时，从普通背包安全补充同类物品。", Category.Player);
        addSetting(threshold);
        addSetting(interval);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        timer = 0;
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (AIControl.isMouseDetached() || mc.player == null || mc.gameMode == null
                || !InventoryActions.canManageInventory(mc)) {
            return;
        }
        if (timer > 0) {
            timer--;
            return;
        }

        for (int hotbar = 0; hotbar < 9; hotbar++) {
            if (replenish(hotbar)) {
                timer = interval.get().intValue();
                return;
            }
        }
    }

    private boolean replenish(int hotbarSlot) {
        Inventory inventory = mc.player.getInventory();
        int thresholdValue = threshold.get().intValue();
        if (!AutoReplenishPolicy.needsRefill(inventory.getItem(hotbarSlot), thresholdValue)) {
            return false;
        }

        List<ItemStack> snapshot = new ArrayList<>(36);
        for (int index = 0; index < 36; index++) {
            snapshot.add(inventory.getItem(index));
        }
        int sourceInventorySlot = AutoReplenishPolicy.findSourceSlot(snapshot, hotbarSlot, thresholdValue);
        if (sourceInventorySlot < InventoryMenu.INV_SLOT_START
                || sourceInventorySlot >= InventoryMenu.INV_SLOT_END) {
            return false;
        }

        InventoryMenu menu = mc.player.inventoryMenu;
        int sourceMenuSlot = sourceInventorySlot;
        int targetMenuSlot = InventoryMenu.USE_ROW_SLOT_START + hotbarSlot;
        if (sourceMenuSlot == targetMenuSlot || !menu.getCarried().isEmpty()) {
            return false;
        }

        Slot source = menu.getSlot(sourceMenuSlot);
        Slot target = menu.getSlot(targetMenuSlot);
        ItemStack sourceStack = source.getItem();
        ItemStack currentTarget = target.getItem();
        if (sourceStack.isEmpty() || currentTarget.isEmpty()
                || !ItemStack.matches(sourceStack.copyWithCount(currentTarget.getCount()), currentTarget)
                || !sourceStack.isStackable() || !currentTarget.isStackable()
                || !source.mayPickup(mc.player) || !target.mayPickup(mc.player)
                || !target.mayPlace(sourceStack) || !source.mayPlace(currentTarget)) {
            return false;
        }

        int before = currentTarget.getCount();
        // Pickup source -> merge into target -> return any overflow to source.
        // The carried stack must be empty before and after, so no accidental swap/drop is possible.
        mc.gameMode.handleInventoryMouseClick(menu.containerId, sourceMenuSlot, 0, ClickType.PICKUP, mc.player);
        mc.gameMode.handleInventoryMouseClick(menu.containerId, targetMenuSlot, 0, ClickType.PICKUP, mc.player);
        if (!menu.getCarried().isEmpty()) {
            mc.gameMode.handleInventoryMouseClick(menu.containerId, sourceMenuSlot, 0, ClickType.PICKUP, mc.player);
        }
        return menu.getCarried().isEmpty() && target.getItem().getCount() > before;
    }
}
