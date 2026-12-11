package mc.basalt.client.utils;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Version-specific fireworks component lookup; Forge 1.20.1 supplies its own implementation. */
public final class RocketItems {
    private RocketItems() {
    }

    public static boolean isNonExplosiveRocket(ItemStack stack) {
        if (stack.isEmpty() || !stack.is(Items.FIREWORK_ROCKET)) return false;
        var fireworks = stack.get(DataComponents.FIREWORKS);
        return fireworks == null || fireworks.explosions().isEmpty();
    }
}
