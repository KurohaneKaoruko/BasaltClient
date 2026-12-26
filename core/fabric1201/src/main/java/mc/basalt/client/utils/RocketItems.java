package mc.basalt.client.utils;

import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Minecraft 1.20.1 NBT equivalent of the shared fireworks-component check. */
public final class RocketItems {
    private RocketItems() {
    }

    public static boolean isNonExplosiveRocket(ItemStack stack) {
        if (stack.isEmpty() || !stack.is(Items.FIREWORK_ROCKET)) return false;
        var fireworks = stack.getTagElement("Fireworks");
        return fireworks == null || fireworks.getList("Explosions", Tag.TAG_COMPOUND).isEmpty();
    }
}
