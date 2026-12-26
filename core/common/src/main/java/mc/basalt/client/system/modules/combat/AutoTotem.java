package mc.basalt.client.system.modules.combat;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.utils.InventoryActions;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Items;
import net.minecraft.world.inventory.ClickType;

public class AutoTotem extends Module {
    /** SWAP 的按钮使用玩家背包副手索引，而非 InventoryMenu 的 45 号槽位。 */
    private static final int OFFHAND_SWAP_BUTTON = 40;

    private final DoubleSetting health = new DoubleSetting("触发血量", 10.0, 1.0, 20.0, 1.0);
    private final BooleanSetting always = new BooleanSetting("始终持有图腾", false);

    public AutoTotem() {
        super("AutoTotem", "自动图腾", "生命值低时自动将图腾换到副手。", Category.Combat);
        addSetting(health);
        addSetting(always);
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (!InventoryActions.canManageInventory(mc)) {
            return;
        }

        if (mc.player.getOffhandItem().getItem() == Items.TOTEM_OF_UNDYING) {
            return;
        }

        if (!always.get() && mc.player.getHealth() + mc.player.getAbsorptionAmount() > health.get()) {
            return;
        }

        int slot = findTotemSlot();
        if (slot == -1) {
            return;
        }

        int syncId = mc.player.inventoryMenu.containerId;
        // 原版副手交换保留鼠标物品，也将原副手物品直接放回图腾原格。
        mc.gameMode.handleInventoryMouseClick(syncId, slot, OFFHAND_SWAP_BUTTON, ClickType.SWAP, mc.player);
    }

    private int findTotemSlot() {
        // InventoryMenu: 9-35 主背包, 36-44 快捷栏（优先消耗主背包，保留快捷栏）
        for (int i = InventoryMenu.INV_SLOT_START; i < InventoryMenu.USE_ROW_SLOT_END; i++) {
            if (mc.player.inventoryMenu.getSlot(i).getItem().getItem() == Items.TOTEM_OF_UNDYING) {
                return i;
            }
        }
        return -1;
    }
}
