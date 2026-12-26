package mc.basalt.client.system.modules.tweaks;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import java.util.List;

/** Version-specific item component access stays out of the interaction code. */
public final class TweakItemData {
    private TweakItemData() { }

    public static List<ItemStack> contents(ItemStack stack) {
        var container = stack.get(DataComponents.CONTAINER);
        if (container != null) return container.stream().map(ItemStack::copy).toList();
        var bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) return java.util.stream.StreamSupport.stream(bundle.items().spliterator(), false).map(ItemStack::copy).toList();
        return List.of();
    }

    public static MapItemSavedData map(ItemStack stack, Level level) {
        var id = stack.get(DataComponents.MAP_ID);
        return id == null ? null : level.getMapData(id);
    }

    public static boolean emptyShulker(ItemStack stack) {
        return contents(stack).stream().allMatch(ItemStack::isEmpty);
    }
}
