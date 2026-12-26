package mc.basalt.client.system.modules.player;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;

/** Minecraft 1.20.1 implementation using the pre-component enchantment API. */
public final class AutoMendEnchantments {
    private AutoMendEnchantments() {
    }

    public static boolean hasMending(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && EnchantmentHelper.getItemEnchantmentLevel(Enchantments.MENDING, stack) > 0;
    }
}
