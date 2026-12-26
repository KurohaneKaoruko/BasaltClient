package mc.basalt.addons.tfc.platform;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import mc.basalt.addons.tfc.knapping.KnappingPattern;
import mc.basalt.addons.tfc.knapping.NativeKnappingAccess;
import net.dries007.tfc.common.container.KnappingContainer;
import net.dries007.tfc.common.recipes.TFCRecipeTypes;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

public final class NeoForgeKnappingAccess extends NativeKnappingAccess {
    @Override protected List<Target> recipes(Minecraft client, KnappingContainer menu) {
        List<Target> result = new ArrayList<>();
        for (var holder : client.level.getRecipeManager().getAllRecipesFor(TFCRecipeTypes.KNAPPING.get())) {
            var recipe = holder.value();
            if (recipe.knappingType().get() != menu.getKnappingType() || !recipe.matchesItem(menu.getOriginalStack())) continue;
            var pattern = recipe.getPattern();
            if (pattern.getWidth() < 1 || pattern.getWidth() > 5 || pattern.getHeight() < 1 || pattern.getHeight() > 5) continue;
            int bits = 0;
            for (int i = 0; i < pattern.getWidth() * pattern.getHeight(); i++) if (pattern.get(i)) bits |= 1 << i;
            ItemStack output = recipe.getResultItem(client.level.registryAccess());
            if (output.isEmpty()) continue;
            result.add(new Target(holder.id().toString(), holder.id(), recipe, output,
                    new KnappingPattern(pattern.getWidth(), pattern.getHeight(), bits, pattern.defaultIsOn())));
        }
        result.sort(Comparator.comparing(Target::id));
        return result;
    }

    @Override protected boolean currentRecipe(Minecraft client, Target target) {
        return client.level.getRecipeManager().byKey((ResourceLocation) target.key()).map(holder -> holder.value() == target.recipe()).orElse(false);
    }

    @Override protected boolean sameItemData(ItemStack first, ItemStack second) {
        return ItemStack.isSameItemSameComponents(first, second);
    }
}
