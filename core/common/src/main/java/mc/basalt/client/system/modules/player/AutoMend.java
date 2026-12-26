package mc.basalt.client.system.modules.player;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.utils.HotbarSelection;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Uses experience bottles at a measured pace to repair equipped Mending gear. */
public class AutoMend extends Module {
    private final DoubleSetting durabilityThreshold = new DoubleSetting("修复耐久阈值%", 80.0, 0.0, 100.0, 1.0);
    private final DoubleSetting interval = new DoubleSetting("投掷间隔tick", 20.0, 1.0, 100.0, 1.0);

    private LocalPlayer trackedPlayer;
    private ClientLevel trackedLevel;
    private int cooldownTicks;
    private int originalSlot = -1;
    private int temporarySlot = -1;

    public AutoMend() {
        super("AutoMend", "自动修补", "装备中的经验修补物品耐久较低时，按间隔使用快捷栏中的经验瓶。", Category.Player);
        addSetting(durabilityThreshold);
        addSetting(interval);
    }

    @Override
    public void onEnable() {
        resetState();
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null || mc.gameMode == null) {
            resetState();
            return;
        }

        if ((trackedPlayer != null && trackedPlayer != player)
                || (trackedLevel != null && trackedLevel != level)) {
            // Do not carry a saved hotbar selection into a new player or world.
            resetState();
        }
        trackedPlayer = player;
        trackedLevel = level;

        finishTemporarySelection(player, level);
        if (cooldownTicks > 0) {
            cooldownTicks--;
            if (cooldownTicks > 0) {
                return;
            }
        }

        boolean[] bottleSlots = findBottleSlots(player);
        int selected = player.getInventory().selected;
        int bottleSlot = AutoMendPolicy.findBottleSlot(bottleSlots, selected);
        AutoMendPolicy.Conditions conditions = new AutoMendPolicy.Conditions(
                mc.gameMode != null && player.containerMenu == player.inventoryMenu,
                player.isAlive() && !player.isDeadOrDying(),
                player.isSpectator(),
                player.isPassenger(),
                mc.screen != null,
                player.isUsingItem(),
                mc.options == null || mc.options.keyUse.isDown(),
                AIControl.isMouseDetached(),
                hasEligibleMendingEquipment(player, bottleSlot == selected),
                bottleSlot >= 0,
                cooldownTicks);
        if (!AutoMendPolicy.mayThrow(conditions)) {
            return;
        }

        if (bottleSlot != selected) {
            originalSlot = selected;
            temporarySlot = bottleSlot;
            HotbarSelection.selectSlot(mc, bottleSlot);
        }

        // Invoke the game-mode interaction once; no synthetic held-use input is left behind.
        mc.gameMode.useItem(player, InteractionHand.MAIN_HAND);
        cooldownTicks = Math.max(1, interval.get().intValue());
    }

    private void finishTemporarySelection(LocalPlayer player, ClientLevel level) {
        if (temporarySlot == -1) {
            return;
        }
        int selected = player.getInventory().selected;
        if (!AutoMendPolicy.shouldRestoreSelection(trackedPlayer == player && trackedLevel == level,
                selected, temporarySlot, originalSlot)) {
            clearTemporarySelection();
            return;
        }
        // A pending item-use animation belongs to the player now; do not cancel it by switching slots.
        if (player.isUsingItem()) {
            return;
        }
        HotbarSelection.selectSlot(mc, originalSlot);
        clearTemporarySelection();
    }

    private boolean hasEligibleMendingEquipment(LocalPlayer player, boolean bottleAlreadySelected) {
        int threshold = durabilityThreshold.get().intValue();
        boolean mainHandEligible = isEligible(player.getMainHandItem(), threshold);
        boolean offhandEligible = isEligible(player.getOffhandItem(), threshold);
        boolean armorEligible = isEligible(player.getItemBySlot(EquipmentSlot.HEAD), threshold)
                || isEligible(player.getItemBySlot(EquipmentSlot.CHEST), threshold)
                || isEligible(player.getItemBySlot(EquipmentSlot.LEGS), threshold)
                || isEligible(player.getItemBySlot(EquipmentSlot.FEET), threshold);
        return AutoMendPolicy.hasTargetAfterBottleSelection(mainHandEligible, offhandEligible,
                armorEligible, bottleAlreadySelected);
    }

    private boolean isEligible(ItemStack stack, int threshold) {
        return !stack.isEmpty() && AutoMendPolicy.isEligibleMendingItem(AutoMendEnchantments.hasMending(stack),
                stack.getDamageValue(), stack.getMaxDamage(), threshold);
    }

    private boolean[] findBottleSlots(LocalPlayer player) {
        boolean[] slots = new boolean[9];
        for (int slot = 0; slot < slots.length; slot++) {
            slots[slot] = player.getInventory().getItem(slot).is(Items.EXPERIENCE_BOTTLE);
        }
        return slots;
    }

    @Override
    public void onDisable() {
        if (mc != null && mc.player != null && mc.level != null) {
            finishTemporarySelection(mc.player, mc.level);
        }
        resetState();
    }

    private void clearTemporarySelection() {
        originalSlot = -1;
        temporarySlot = -1;
    }

    private void resetState() {
        trackedPlayer = null;
        trackedLevel = null;
        cooldownTicks = 0;
        clearTemporarySelection();
    }
}
