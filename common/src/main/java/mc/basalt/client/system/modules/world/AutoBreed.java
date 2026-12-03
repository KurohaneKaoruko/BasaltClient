package mc.basalt.client.system.modules.world;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.utils.HotbarSelection;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** Feeds nearby adult animals with a matching hotbar item without attacking anything else. */
public class AutoBreed extends Module {
    private final DoubleSetting range = new DoubleSetting("范围", 4.0, 1.0, 8.0, 0.1);
    private final DoubleSetting cooldown = new DoubleSetting("同一生物冷却tick", 20.0, 4.0, 100.0, 1.0);
    private final BooleanSetting autoSwitch = new BooleanSetting("自动切换食物", true);

    private final Map<Integer, Integer> cooldowns = new HashMap<>();
    private ClientLevel activeLevel;
    private LocalPlayer switchedPlayer;
    private int originalSlot = -1;
    private int autoSelectedSlot = -1;
    private int lastObservedSlot = -1;
    private boolean manualOverride;

    public AutoBreed() {
        super("AutoBreed", "自动繁殖", "使用快捷栏中的合适食物喂养附近成年动物，并安全恢复原快捷栏。", Category.World);
        addSetting(range);
        addSetting(cooldown);
        addSetting(autoSwitch);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        cooldowns.clear();
        clearSelection();
        activeLevel = null;
        switchedPlayer = null;
        lastObservedSlot = -1;
        manualOverride = false;
    }

    @Override
    public void onDisable() {
        restoreAutoSelectedSlot();
        cooldowns.clear();
        clearSelection();
        activeLevel = null;
        switchedPlayer = null;
        lastObservedSlot = -1;
        manualOverride = false;
        super.onDisable();
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            restoreAutoSelectedSlot();
            return;
        }
        if (AIControl.isMouseDetached()) {
            restoreAutoSelectedSlot();
            return;
        }
        if (activeLevel != null && activeLevel != mc.level) {
            restoreAutoSelectedSlot();
            cooldowns.clear();
            lastObservedSlot = -1;
            manualOverride = false;
        }
        activeLevel = mc.level;
        detectManualHotbarChange();
        decrementCooldowns();

        if (mc.screen != null || mc.player.containerMenu != mc.player.inventoryMenu
                || !mc.player.isAlive() || mc.player.isDeadOrDying() || mc.player.isSpectator()
                || mc.player.isUsingItem() || mc.options.keyUse.isDown()) {
            return;
        }

        Animal target = findTarget(mc.player.getMainHandItem());
        if (target == null && autoSwitch.get() && !manualOverride) {
            FoodTarget selection = findFoodForTarget();
            if (selection != null) {
                selectFood(selection.slot());
                return;
            }
        }
        if (target == null) {
            if (findTarget(mc.player.getMainHandItem()) == null) {
                restoreAutoSelectedSlot();
            }
            return;
        }

        if (!AutoBreedPolicy.eligible(target.isAlive() && !target.isDeadOrDying(), !target.isBaby(),
                target.isInLove(), target.isFood(mc.player.getMainHandItem()), mc.player.distanceToSqr(target),
                range.get() * range.get(), cooldowns.getOrDefault(target.getId(), 0))) {
            return;
        }

        if (mc.gameMode.interact(mc.player, target, InteractionHand.MAIN_HAND).consumesAction()) {
            mc.player.swing(InteractionHand.MAIN_HAND);
            cooldowns.put(target.getId(), cooldown.get().intValue());
        }
    }

    private Animal findTarget(ItemStack held) {
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof Animal animal) || !animal.isAlive() || animal.isDeadOrDying()
                    || animal.isBaby() || animal.isInLove()
                    || mc.player.distanceToSqr(animal) > range.get() * range.get()
                    || cooldowns.getOrDefault(animal.getId(), 0) > 0 || !animal.isFood(held)) {
                continue;
            }
            return animal;
        }
        return null;
    }

    private FoodTarget findFoodForTarget() {
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof Animal animal) || !animal.isAlive() || animal.isDeadOrDying()
                    || animal.isBaby() || animal.isInLove()
                    || mc.player.distanceToSqr(animal) > range.get() * range.get()
                    || cooldowns.getOrDefault(animal.getId(), 0) > 0) {
                continue;
            }
            for (int slot = 0; slot < 9; slot++) {
                if (animal.isFood(mc.player.getInventory().getItem(slot))) {
                    return new FoodTarget(slot);
                }
            }
        }
        return null;
    }

    private void selectFood(int slot) {
        if (slot < 0 || slot >= 9 || mc.player.getInventory().selected == slot) {
            return;
        }
        if (autoSelectedSlot < 0) originalSlot = mc.player.getInventory().selected;
        autoSelectedSlot = slot;
        switchedPlayer = mc.player;
        HotbarSelection.selectSlot(mc, slot);
        lastObservedSlot = slot;
    }

    private void detectManualHotbarChange() {
        int selected = mc.player.getInventory().selected;
        if (lastObservedSlot < 0) {
            lastObservedSlot = selected;
            return;
        }
        if (selected == lastObservedSlot) {
            return;
        }
        boolean moduleSelection = autoSelectedSlot >= 0 && selected == autoSelectedSlot;
        lastObservedSlot = selected;
        if (!moduleSelection) {
            clearSelection();
            manualOverride = true;
        }
    }

    private void decrementCooldowns() {
        Iterator<Map.Entry<Integer, Integer>> iterator = cooldowns.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, Integer> entry = iterator.next();
            int remaining = entry.getValue() - 1;
            if (remaining <= 0) iterator.remove();
            else entry.setValue(remaining);
        }
    }

    private void restoreAutoSelectedSlot() {
        if (mc.player != null && mc.player == switchedPlayer && autoSelectedSlot >= 0 && originalSlot >= 0
                && mc.player.getInventory().selected == autoSelectedSlot) {
            HotbarSelection.selectSlot(mc, originalSlot);
            lastObservedSlot = originalSlot;
        }
        clearSelection();
    }

    private void clearSelection() {
        switchedPlayer = null;
        originalSlot = -1;
        autoSelectedSlot = -1;
    }

    private record FoodTarget(int slot) {
    }
}
