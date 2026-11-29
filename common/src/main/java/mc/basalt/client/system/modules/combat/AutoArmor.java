package mc.basalt.client.system.modules.combat;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.utils.InventoryActions;
import net.minecraft.world.entity.EquipmentSlot;

public class AutoArmor extends Module {
    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD
    };
    private final DoubleSetting delay = new DoubleSetting("延迟", 5.0, 0.0, 20.0, 1.0);
    private int timer = 0;

    public AutoArmor() {
        super("AutoArmor", "自动穿甲", "自动装备最好的护甲。", Category.Combat);
        addSetting(delay);
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (!InventoryActions.canManageInventory(mc)) {
            timer = 0;
            return;
        }
        if (++timer < delay.get()) return;
        timer = 0;
        for (EquipmentSlot equipmentSlot : ARMOR_SLOTS) {
            int source = InventoryActions.bestArmorSlot(mc.player.inventoryMenu.slots, equipmentSlot);
            if (source != -1 && InventoryActions.equipArmor(mc, source, equipmentSlot)) return;
        }
    }

    @Override
    public void onEnable() {
        timer = 0;
    }

    @Override
    public void onDisable() {
        timer = 0;
    }
}
