package mc.basalt.client.system.modules.tweaks;

import net.minecraft.world.ContainerHelper;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import java.util.List;

public final class TweakItemData {
    private TweakItemData() { }

    public static List<ItemStack> contents(ItemStack stack) {
        var tag = stack.getTagElement("BlockEntityTag");
        if (tag == null) return List.of();
        var items = NonNullList.withSize(27, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items);
        return items.stream().map(ItemStack::copy).toList();
    }

    public static MapItemSavedData map(ItemStack stack, Level level) {
        return MapItem.getSavedData(stack, level);
    }

    public static boolean emptyShulker(ItemStack stack) {
        return contents(stack).stream().allMatch(ItemStack::isEmpty);
    }
}
