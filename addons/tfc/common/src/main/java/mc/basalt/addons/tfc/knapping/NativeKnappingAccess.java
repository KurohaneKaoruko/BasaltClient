package mc.basalt.addons.tfc.knapping;

import java.util.List;
import net.dries007.tfc.client.screen.KnappingScreen;
import net.dries007.tfc.client.screen.button.KnappingButton;
import net.dries007.tfc.common.container.KnappingContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;

/** Shared native interactions; only recipe and item-data APIs differ between MC versions. */
public abstract class NativeKnappingAccess implements KnappingAccess {
    private Object cachedContext;
    private List<Target> targets = List.of();

    protected abstract List<Target> recipes(Minecraft client, KnappingContainer menu);
    protected abstract boolean currentRecipe(Minecraft client, Target target);
    protected abstract boolean sameItemData(ItemStack first, ItemStack second);

    public final KnappingBatchSession batch(Minecraft client, Target target, int count, long tick) {
        return new KnappingBatchSession(client, target, count, tick, this::sameItemData, () -> currentRecipe(client, target));
    }

    @Override public boolean isScreen(Screen screen) { return screen instanceof KnappingScreen; }

    @Override public View observe(Minecraft client, Target target) {
        if (client.player == null || client.level == null || !(client.screen instanceof KnappingScreen screen)
                || !(client.player.containerMenu instanceof KnappingContainer menu) || screen.getMenu() != menu) return null;
        Object context = List.of(client.level, client.player, screen, menu, client.level.getRecipeManager(),
                menu.getKnappingType(), menu.getOriginalStack());
        boolean recipeValid = target == null || currentRecipe(client, target);
        if (!context.equals(cachedContext) || !recipeValid) {
            targets = List.copyOf(recipes(client, menu));
            cachedContext = context;
        }
        var pattern = menu.getPattern();
        if (pattern.getWidth() != 5 || pattern.getHeight() != 5) return null;
        int mask = 0;
        for (int i = 0; i < 25; i++) if (pattern.get(i)) mask |= 1 << i;
        int amount = menu.getKnappingType().amountToConsume();
        boolean onComplete = menu.getKnappingType().consumeAfterComplete();
        ItemStack original = menu.getOriginalStack(), live = menu.getTargetStack();
        // The client does not receive the server's hasBeenModified flag. Exact first-chip
        // exhaustion is nevertheless a valid native menu, not a material replacement.
        boolean exhausted = !onComplete && mask != KnappingPattern.FULL && live.isEmpty() && original.getCount() == amount;
        boolean material = amount >= 0 && (menu.stillValid(client.player) || exhausted)
                && validMaterial(original, live, amount, onComplete, mask);
        ItemStack output = menu.getSlot(KnappingContainer.SLOT_OUTPUT).getItem();
        boolean matches = target != null && !output.isEmpty() && output.getCount() == target.result().getCount()
                && sameItemData(output, target.result());
        return new View(context, mask, material, recipeValid, matches, amount, onComplete,
                client.player.isCreative(), targets, screen.getGuiLeft(), screen.getGuiTop());
    }

    private boolean validMaterial(ItemStack original, ItemStack live, int amount, boolean onComplete, int mask) {
        return KnappingMaterial.valid(original.getCount(), live.getCount(), amount, onComplete,
                mask != KnappingPattern.FULL, !live.isEmpty() && sameItemData(original, live));
    }

    @Override public boolean clickCell(Minecraft client, int cell) {
        if (cell < 0 || cell >= 25 || !(client.screen instanceof KnappingScreen screen)
                || client.player == null || screen.getMenu() != client.player.containerMenu
                || !screen.getMenu().getPattern().get(cell)) return false;
        for (var child : screen.children()) {
            if (!(child instanceof KnappingButton button) || button.id != cell || !button.active || !button.visible) continue;
            // Exactly the native path: client prediction, button visibility, TFC packet and click sound.
            double x = button.getX() + button.getWidth() / 2.0, y = button.getY() + button.getHeight() / 2.0;
            screen.mouseClicked(x, y, 0);
            screen.mouseReleased(x, y, 0);
            return !screen.getMenu().getPattern().get(cell);
        }
        return false;
    }

    @Override public void invalidate() { cachedContext = null; targets = List.of(); }
}
