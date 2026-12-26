package mc.basalt.client.system.modules.player;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Food validation also guards the direct automatic item-use path against stale slots. */
public final class AutoEatTests {
    private static int checks;

    private AutoEatTests() {
    }

    public static void main(String[] args) {
        check(AutoEat.isAllowedFood(new ItemStack(Items.BREAD), true), "Bread remains an eligible food");
        check(AutoEat.isAllowedFood(new ItemStack(Items.COOKED_BEEF), true), "Cooked beef remains eligible");
        check(!AutoEat.isAllowedFood(ItemStack.EMPTY, false), "An exhausted stack cannot start item use");
        check(!AutoEat.isAllowedFood(new ItemStack(Items.CHEST), false), "A replacement block cannot start item use");
        check(!AutoEat.isAllowedFood(new ItemStack(Items.WATER_BUCKET), false), "A replacement bucket cannot start item use");
        check(!AutoEat.isAllowedFood(new ItemStack(Items.ROTTEN_FLESH), true), "Safe mode excludes rotten flesh");
        check(!AutoEat.isAllowedFood(new ItemStack(Items.SPIDER_EYE), true), "Safe mode excludes spider eyes");
        check(AutoEat.isAllowedFood(new ItemStack(Items.ROTTEN_FLESH), false), "Disabling safe mode still permits edible unsafe food");
        check(!new AutoEat().useFoodWithoutInteraction(), "An idle module leaves manual right-click routing unchanged");
        System.out.println("AutoEat checks passed: " + checks);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
