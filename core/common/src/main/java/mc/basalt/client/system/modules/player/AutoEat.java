package mc.basalt.client.system.modules.player;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.utils.HotbarSelection;
import mc.basalt.client.utils.InstantItemUse;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.client.multiplayer.ClientLevel;
import com.mojang.blaze3d.platform.InputConstants;
import org.lwjgl.glfw.GLFW;

import java.util.Set;

public class AutoEat extends Module {
    private static final Set<Item> UNSAFE_FOODS = Set.of(
            Items.ROTTEN_FLESH,
            Items.SPIDER_EYE,
            Items.POISONOUS_POTATO,
            Items.PUFFERFISH,
            Items.CHICKEN,
            Items.SUSPICIOUS_STEW);

    private final DoubleSetting hunger = new DoubleSetting("饥饿阈值", 14.0, 1.0, 19.0, 1.0);
    private final BooleanSetting safeFoodOnly = new BooleanSetting("仅安全食物", true);

    private boolean eating;
    private int previousSlot = -1;
    private int foodSlot = -1;
    private ClientLevel eatingLevel;

    public AutoEat() {
        super("AutoEat", "自动进食", "饥饿值过低时自动吃快捷栏中的食物。", Category.Player);
        addSetting(hunger);
        addSetting(safeFoodOnly);
    }

    @EventHandler(priority = 200)
    public void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.gameMode == null || !mc.player.isAlive() || mc.player.isSpectator()
                || eating && mc.level != eatingLevel) {
            stopEating();
            return;
        }

        boolean needFood = mc.player.getFoodData().getFoodLevel() <= hunger.get();

        if (eating) {
            if (!needFood || mc.screen != null || mc.player.getInventory().selected != foodSlot) {
                stopEating();
                return;
            }

            if (!mc.player.isUsingItem()) {
                int slot = findFoodSlot();
                if (slot == -1) {
                    stopEating();
                    return;
                }
                HotbarSelection.selectSlot(mc, slot);
                foodSlot = slot;
            }
            mc.options.keyUse.setDown(true);
        } else if (needFood && InstantItemUse.canInteract(mc) && !mc.options.keyUse.isDown() && !mc.options.keyAttack.isDown()) {
            int slot = findFoodSlot();
            if (slot == -1) {
                return;
            }
            previousSlot = mc.player.getInventory().selected;
            eating = true;
            eatingLevel = mc.level;
            foodSlot = slot;
            HotbarSelection.selectSlot(mc, slot);
            mc.options.keyUse.setDown(true);
        }
    }

    /** Own the automatic use attempt so vanilla cannot first click a block or entity. */
    public boolean useFoodWithoutInteraction() {
        if (!eating) return false;

        // Cancel this attempt even if the food/session changed; never fall through to the offhand.
        if (mc.player == null || mc.level == null || mc.gameMode == null || mc.level != eatingLevel
                || !mc.player.isAlive() || mc.player.isSpectator() || mc.screen != null
                || mc.player.getInventory().selected != foodSlot
                || mc.player.getFoodData().getFoodLevel() > hunger.get()
                || !isAllowedFood(mc.player.getMainHandItem(), safeFoodOnly.get())) {
            stopEating();
            return true;
        }
        if (mc.gameMode.isDestroying() || mc.player.isHandsBusy() || mc.player.isUsingItem()) return true;

        ItemStack stack = mc.player.getMainHandItem();
        if (!stack.isItemEnabled(mc.level.enabledFeatures())) return true;

        var result = mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        if (result.consumesAction()) {
            if (result.shouldSwing()) mc.player.swing(InteractionHand.MAIN_HAND);
            mc.gameRenderer.itemInHandRenderer.itemUsed(InteractionHand.MAIN_HAND);
        }
        return true;
    }

    private void stopEating() {
        if (!eating) {
            return;
        }
        eating = false;
        mc.options.keyUse.setDown(physicalUseHeld());
        if (previousSlot != -1 && mc.player != null && mc.level == eatingLevel
                && mc.player.getInventory().selected == foodSlot) {
            HotbarSelection.selectSlot(mc, previousSlot);
        }
        previousSlot = -1;
        foodSlot = -1;
        eatingLevel = null;
    }

    private boolean physicalUseHeld() {
        if (mc.screen != null || !mc.isWindowActive()) return false;
        var key = InputConstants.getKey(mc.options.keyUse.saveString());
        long window = mc.getWindow().getWindow();
        if (key.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(window, key.getValue()) == GLFW.GLFW_PRESS;
        }
        if (key.getType() == InputConstants.Type.KEYSYM && key.getValue() >= 0) {
            return InputConstants.isKeyDown(window, key.getValue());
        }
        if (key.getType() == InputConstants.Type.SCANCODE) {
            for (int code = GLFW.GLFW_KEY_SPACE; code <= GLFW.GLFW_KEY_LAST; code++) {
                if (GLFW.glfwGetKeyScancode(code) == key.getValue() && InputConstants.isKeyDown(window, code)) return true;
            }
        }
        return false;
    }

    @Override
    public void onDisable() {
        stopEating();
    }

    private int findFoodSlot() {
        int bestSlot = -1;
        int bestNutrition = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            FoodProperties food = stack.get(DataComponents.FOOD);
            if (!isAllowedFood(stack, safeFoodOnly.get())) continue;
            if (food.nutrition() > bestNutrition) {
                bestNutrition = food.nutrition();
                bestSlot = i;
            }
        }
        return bestSlot;
    }

    static boolean isAllowedFood(ItemStack stack, boolean safeFoodOnly) {
        return !stack.isEmpty() && stack.get(DataComponents.FOOD) != null
                && (!safeFoodOnly || !UNSAFE_FOODS.contains(stack.getItem()));
    }
}
