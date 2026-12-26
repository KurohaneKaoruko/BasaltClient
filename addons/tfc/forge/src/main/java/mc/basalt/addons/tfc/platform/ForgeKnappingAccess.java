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

public final class ForgeKnappingAccess extends NativeKnappingAccess {
    @Override protected List<Target> recipes(Minecraft client, KnappingContainer menu) {
        List<Target> result = new ArrayList<>();
        for (var recipe : client.level.getRecipeManager().getAllRecipesFor(TFCRecipeTypes.KNAPPING.get())) {
            if (recipe.getKnappingType() != menu.getKnappingType() || !recipe.matchesItem(menu.getOriginalStack())) continue;
            var pattern = recipe.getPattern();
            if (pattern.getWidth() < 1 || pattern.getWidth() > 5 || pattern.getHeight() < 1 || pattern.getHeight() > 5) continue;
            int bits = 0;
            for (int i = 0; i < pattern.getWidth() * pattern.getHeight(); i++) if (pattern.get(i)) bits |= 1 << i;
            ItemStack output = recipe.getResultItem(client.level.registryAccess());
            if (output.isEmpty()) continue;
            result.add(new Target(recipe.getId().toString(), recipe.getId(), recipe, output,
                    new KnappingPattern(pattern.getWidth(), pattern.getHeight(), bits, pattern.isOutsideSlotRequired())));
        }
        result.sort(Comparator.comparing(Target::id));
        return result;
    }

    @Override protected boolean currentRecipe(Minecraft client, Target target) {
        return client.level.getRecipeManager().byKey((ResourceLocation) target.key()).orElse(null) == target.recipe();
    }

    @Override protected boolean sameItemData(ItemStack first, ItemStack second) {
        return ItemStack.isSameItemSameTags(first, second);
    }
}
