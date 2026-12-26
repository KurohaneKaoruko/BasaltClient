package mc.basalt.addons.tfc.knapping;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import mc.basalt.client.ui.theme.Lang;
import net.dries007.tfc.client.screen.KnappingScreen;
import net.dries007.tfc.common.container.KnappingContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;

/** Native, unpredicted collection and one-shot reopening between individually verified crafts. */
public final class KnappingBatchSession {
    private final Minecraft client;
    private final KnappingAccess.Target target;
    private final KnappingBatch progress;
    private final BiPredicate<ItemStack, ItemStack> same;
    private final BooleanSupplier recipeValid;
    private final Object level, player, connection, recipes, type;
    private final InteractionHand hand;
    private final int hotbar, amount;
    private final boolean creative, onComplete;
    private final ItemStack material;
    private KnappingScreen screen;
    private KnappingContainer menu;
    private int inventoryBefore, expectedSource;
    private String reason = "";

    KnappingBatchSession(Minecraft client, KnappingAccess.Target target, int count, long tick,
            BiPredicate<ItemStack, ItemStack> same, BooleanSupplier recipeValid) {
        this.client = client; this.target = target; this.same = same; this.recipeValid = recipeValid;
        if (client.player == null || client.level == null || client.getConnection() == null
                || !(client.screen instanceof KnappingScreen nativeScreen)
                || client.player.containerMenu != nativeScreen.getMenu()) throw new IllegalArgumentException("No native knapping menu");
        screen = nativeScreen; menu = nativeScreen.getMenu();
        ItemStack source = menu.getTargetStack();
        hand = source == client.player.getMainHandItem() ? InteractionHand.MAIN_HAND
                : source == client.player.getOffhandItem() ? InteractionHand.OFF_HAND : null;
        if (hand == null || source.isEmpty() || same.test(source, target.result())) throw new IllegalArgumentException("Ambiguous batch source");
        level = client.level; player = client.player; connection = client.getConnection(); recipes = client.level.getRecipeManager();
        type = menu.getKnappingType(); amount = menu.getKnappingType().amountToConsume(); onComplete = menu.getKnappingType().consumeAfterComplete();
        if (amount <= 0) throw new IllegalArgumentException("Invalid material cost");
        creative = client.player.isCreative(); hotbar = client.player.getInventory().selected; material = menu.getOriginalStack().copy();
        progress = new KnappingBatch(count, tick);
    }

    public KnappingAccess.Target target() { return target; }
    public KnappingBatch progress() { return progress; }
    public boolean running() { return progress.running(); }
    public String reason() { return reason; }
    public void stop(String reason) { if (running()) { this.reason = reason; progress.stop(); } }

    private boolean identityValid() {
        return client.level == level && client.player == player && client.getConnection() == connection
                && client.level.getRecipeManager() == recipes && recipeValid.getAsBoolean() && client.player.isAlive()
                && client.player.isCreative() == creative && !client.player.isSpectator()
                && client.player.getInventory().selected == hotbar && client.player.containerMenu.getCarried().isEmpty();
    }

    public boolean canFit() {
        int remaining = target.result().getCount();
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = client.player.getInventory().getItem(slot);
            if (stack.isEmpty()) remaining -= Math.min(client.player.getInventory().getMaxStackSize(), target.result().getMaxStackSize());
            else if (same.test(stack, target.result())) remaining -= Math.max(0, Math.min(stack.getMaxStackSize(), client.player.getInventory().getMaxStackSize()) - stack.getCount());
            if (remaining <= 0) return true;
        }
        return false;
    }

    private int inventoryCount() {
        int count = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = client.player.getInventory().getItem(slot);
            if (!stack.isEmpty() && same.test(stack, target.result())) count += stack.getCount();
        }
        return count;
    }

    public boolean validCraft() {
        if (!identityValid() || client.screen != screen || client.player.containerMenu != menu) {
            stop(Lang.get("玩家、配方或原生界面已变化", "Player, recipe or native menu changed")); return false;
        }
        if (!canFit()) { stop(Lang.get("背包空间不足；未开始下一份", "Inventory full; next craft was not started")); return false; }
        return true;
    }

    public void collect(long tick) {
        if (!running() || progress.state() != KnappingBatch.State.CRAFTING || !validCraft()) return;
        ItemStack output = menu.getSlot(KnappingContainer.SLOT_OUTPUT).getItem();
        if (output.isEmpty() || output.getCount() != target.result().getCount() || !same.test(output, target.result())) {
            stop(Lang.get("目标成品尚未确认", "Target result was not confirmed")); return;
        }
        inventoryBefore = inventoryCount();
        int cost = creative && !onComplete ? 0 : amount;
        expectedSource = menu.getOriginalStack().getCount() - cost;
        progress.collecting(tick);
        // No local QUICK_MOVE prediction: subsequent inventory/output changes are server updates.
        client.player.connection.send(new ServerboundContainerClickPacket(menu.containerId, menu.getStateId(),
                KnappingContainer.SLOT_OUTPUT, 0, ClickType.QUICK_MOVE, menu.getCarried().copy(), new Int2ObjectOpenHashMap<>()));
    }

    /** True only when a newly opened, unchanged native menu is ready for the next single-craft run. */
    public boolean advance(long tick) {
        if (!running()) return false;
        if (!identityValid()) { stop(Lang.get("玩家、材料或配方上下文已变化", "Player, material or recipe context changed")); return false; }
        if (progress.timedOut(tick)) { stop(Lang.get("收取或重开界面超时；不会重发", "Collection/reopening timed out; no retries")); return false; }
        if (progress.state() == KnappingBatch.State.CRAFTING) return false;
        if (progress.state() == KnappingBatch.State.COLLECTING) return collection(tick);
        return reopened(tick);
    }

    private boolean collection(long tick) {
        ItemStack source = client.player.getItemInHand(hand);
        boolean open = client.screen == screen && client.player.containerMenu == menu;
        // TFC may close an exhausted source menu as soon as its real collection update arrives.
        // Manual screen input already cancels the batch; accept this closure only with the
        // exact authoritative source decrement AND inventory gain below, and never reopen it.
        boolean exhaustedClosure = expectedSource == 0 && source.isEmpty() && client.screen == null
                && client.player.containerMenu == client.player.inventoryMenu;
        if (!open && !exhaustedClosure) {
            stop(Lang.get("收取期间界面改变；已停止", "Menu changed during collection; stopped")); return false;
        }
        boolean sourceMatches = expectedSource == 0 ? source.isEmpty()
                : !source.isEmpty() && same.test(source, material) && source.getCount() == expectedSource;
        if (open && !menu.getSlot(KnappingContainer.SLOT_OUTPUT).getItem().isEmpty() || !sourceMatches
                || inventoryCount() != inventoryBefore + target.result().getCount()) return false;
        progress.collected(tick);
        if (!running()) return false;
        if (source.isEmpty() || source.getCount() < amount || !canFit()) {
            stop(Lang.get("原料或背包空间不足；已保留已做成品", "Insufficient material or inventory space; completed output retained")); return false;
        }
        client.player.closeContainer();
        if (client.screen != null || client.player.containerMenu != client.player.inventoryMenu || client.gameMode == null) {
            stop(Lang.get("原生界面未正常关闭", "Native menu did not close normally")); return false;
        }
        client.gameMode.useItem(client.player, hand);
        return false;
    }

    private boolean reopened(long tick) {
        if (client.screen == null && client.player.containerMenu == client.player.inventoryMenu) return false;
        if (!(client.screen instanceof KnappingScreen next) || next == screen || next.getMenu() == menu
                || client.player.containerMenu != next.getMenu() || next.getMenu().getKnappingType() != type) {
            stop(Lang.get("重开后不是预期的削制界面", "Reopened menu was not the expected knapping screen")); return false;
        }
        ItemStack source = client.player.getItemInHand(hand);
        if (source.isEmpty() || source.getCount() != expectedSource || !same.test(source, material)
                || !same.test(next.getMenu().getOriginalStack(), material)) {
            stop(Lang.get("重开后的原料已变化", "Material changed while reopening")); return false;
        }
        screen = next; menu = next.getMenu();
        progress.reopened(tick);
        return true;
    }
}
