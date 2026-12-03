package mc.basalt.client.system.modules.player;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;

/** Version-specific enchantment lookup boundary; the Forge 1.20.1 source provides its own implementation. */
public final class AutoMendEnchantments {
    private AutoMendEnchantments() {
    }

    public static boolean hasMending(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        for (var entry : stack.getEnchantments().entrySet()) {
            if (entry.getKey().is(Enchantments.MENDING) && entry.getIntValue() > 0) {
                return true;
            }
        }
        return false;
    }
}
