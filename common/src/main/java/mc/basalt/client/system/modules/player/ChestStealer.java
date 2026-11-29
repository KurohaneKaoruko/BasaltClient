package mc.basalt.client.system.modules.player;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.DoubleSetting;

import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.ContainerInput;

public class ChestStealer extends Module {
    private final DoubleSetting delay = new DoubleSetting("延迟", 100.0, 0.0, 1000.0, 10.0);
    private long lastClickTime = 0;

    public ChestStealer() {
        super("ChestStealer", "自动拿取", "自动拿取箱子中的物品。", Category.Player);
        addSetting(delay);
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.gameMode == null)
            return;

        if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> containerScreen
                && containerScreen.getMenu() instanceof ChestMenu handler) {

            if (System.currentTimeMillis() - lastClickTime < delay.get())
                return;

            int rows = handler.getRowCount();
            int chestSlots = rows * 9;
            boolean empty = true;

            for (int i = 0; i < chestSlots; i++) {
                Slot slot = handler.getSlot(i);
                if (slot.hasItem()) {
                    empty = false;
                    mc.gameMode.handleContainerInput(handler.containerId, i, 0, ContainerInput.QUICK_MOVE, mc.player);
                    lastClickTime = System.currentTimeMillis();
                    return; // One item per delay
                }
            }

            if (empty) {
                mc.player.closeContainer();
            }
        }
    }
}
