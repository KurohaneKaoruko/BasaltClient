package mc.basalt.client.utils;

import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.session.SessionIsolation;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.system.modules.ai.AILocalControl;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import java.util.function.Predicate;

/** One immediate item interaction, with the selected slot synchronized before use and after restoration. */
public final class InstantItemUse {
    private InstantItemUse() {
    }

    public static boolean canInteract(Minecraft client) {
        return canControl(client) && !client.gameMode.isDestroying();
    }

    public static boolean canAutomate(Minecraft client) {
        return canInteract(client) && !client.options.keyUse.isDown() && !client.options.keyAttack.isDown();
    }

    /** Use the hit box for reach, so large animals can be approached from the side. */
    public static boolean reachable(Minecraft mc, Entity target, double radius) {
        double reach = mc.player.entityInteractionRange();
        return target != mc.player && target.isAlive() && !target.isRemoved() && target.level() == mc.level
                && mc.player.distanceToSqr(target) <= radius * radius
                && target.getBoundingBox().distanceToSqr(mc.player.getEyePosition()) <= reach * reach
                && mc.player.hasLineOfSight(target);
    }

    /** Same input ownership rules for starting an interaction and continuing a block break. */
    public static boolean canControl(Minecraft client) {
        return client != null && client.isSameThread() && client.player != null && client.level != null
                && client.gameMode != null && client.getConnection() != null && client.screen == null
                && client.player.isAlive() && !client.player.isSpectator() && !client.player.isPassenger()
                && !client.player.isUsingItem() && !AILocalControl.active() && !AIControl.isMiningActive()
                && client.player.containerMenu == client.player.inventoryMenu
                && client.player.inventoryMenu.getCarried().isEmpty() && !AIControl.isMouseDetached()
                && !SessionIsolation.isBackgroundContext()
                && !moduleEnabled("Blink") && !moduleEnabled("Freecam");
    }

    public static boolean moduleEnabled(String name) {
        if (!Modules.initialized()) return false;
        var module = Modules.get().getByName(name);
        return module != null && module.isEnabled();
    }

    /** Only use with instant items such as pearls and rockets, never food or charged weapons. */
    public static boolean use(Minecraft client, Predicate<ItemStack> eligible, boolean allowOffhand) {
        if (!canInteract(client)) return false;
        if (allowOffhand && usable(client, client.player.getOffhandItem(), eligible)) {
            return interact(client, InteractionHand.OFF_HAND);
        }
        int selected = client.player.getInventory().selected;
        int slot = usable(client, client.player.getMainHandItem(), eligible) ? selected : -1;
        for (int candidate = 0; candidate < 9 && slot < 0; candidate++) {
            if (usable(client, client.player.getInventory().getItem(candidate), eligible)) slot = candidate;
        }
        if (slot < 0) return false;
        try {
            HotbarSelection.selectSlot(client, slot);
            return interact(client, InteractionHand.MAIN_HAND);
        } finally {
            HotbarSelection.selectSlot(client, selected);
        }
    }

    private static boolean usable(Minecraft client, ItemStack stack, Predicate<ItemStack> eligible) {
        return !stack.isEmpty() && eligible.test(stack) && !client.player.getCooldowns().isOnCooldown(stack.getItem());
    }

    private static boolean interact(Minecraft client, InteractionHand hand) {
        InteractionResult result = client.gameMode.useItem(client.player, hand);
        if (result.shouldSwing()) client.player.swing(hand);
        return result.consumesAction();
    }
}
