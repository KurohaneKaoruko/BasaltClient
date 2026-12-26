package mc.basalt.client.system.config;

import mc.basalt.client.system.modules.movement.AutoWalkPolicy;
import mc.basalt.client.system.modules.player.AutoReplenishPolicy;
import mc.basalt.client.system.modules.render.StorageESPPolicy;
import mc.basalt.client.system.modules.world.AutoBreedPolicy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/** Pure safety-policy checks for the four utility modules in the first batch. */
public final class UtilityModulePolicyTests {
    private static int checks;

    private UtilityModulePolicyTests() {
    }

    public static void main(String[] args) {
        autoReplenish();
        autoWalk();
        autoBreed();
        storageEsp();
        System.out.println("Utility module policy checks passed: " + checks);
    }

    private static void autoReplenish() {
        List<ItemStack> inventory = new ArrayList<>(java.util.Collections.nCopies(36, ItemStack.EMPTY));
        inventory.set(0, new ItemStack(Items.OAK_PLANKS, 3));
        inventory.set(9, new ItemStack(Items.OAK_PLANKS, 12));
        inventory.set(10, new ItemStack(Items.OAK_PLANKS, 24));
        inventory.set(11, new ItemStack(Items.SPRUCE_PLANKS, 64));

        check(AutoReplenishPolicy.needsRefill(inventory.get(0), 4), "A nonempty low hotbar stack needs refill");
        check(!AutoReplenishPolicy.needsRefill(ItemStack.EMPTY, 4), "Empty slots are not guessed as depleted items");
        check(!AutoReplenishPolicy.needsRefill(new ItemStack(Items.OAK_PLANKS, 5), 4), "Stacks above threshold are left alone");
        check(AutoReplenishPolicy.findSourceSlot(inventory, 0, 4) == 10,
                "Choose the fullest exact-match source from the main inventory");
        check(AutoReplenishPolicy.findSourceSlot(inventory, 0, 2) == -1,
                "A hotbar stack above the configured threshold is not replenished");
        check(AutoReplenishPolicy.findSourceSlot(inventory, 1, 4) == -1,
                "An empty hotbar slot is not treated as a refill request");

        inventory.set(0, new ItemStack(Items.DIAMOND_PICKAXE, 1));
        inventory.set(10, new ItemStack(Items.DIAMOND_PICKAXE, 1));
        check(!AutoReplenishPolicy.needsRefill(inventory.get(0), 4)
                        && AutoReplenishPolicy.findSourceSlot(inventory, 0, 4) == -1,
                "Non-stackable tools are never swapped as replenishment candidates");
        check(AutoReplenishPolicy.findSourceSlot(List.of(), 0, 4) == -1,
                "Malformed or incomplete inventory snapshots fail closed");
    }

    private static void autoWalk() {
        check(AutoWalkPolicy.movement("前进").equals(new AutoWalkPolicy.Movement(1, 0)), "Forward mode sets only forward input");
        check(AutoWalkPolicy.movement("后退").equals(new AutoWalkPolicy.Movement(-1, 0)), "Backward mode sets only backward input");
        check(AutoWalkPolicy.movement("左移").equals(new AutoWalkPolicy.Movement(0, -1)), "Left mode sets only left input");
        check(AutoWalkPolicy.movement("右移").equals(new AutoWalkPolicy.Movement(0, 1)), "Right mode sets only right input");
        check(AutoWalkPolicy.mayControl(true, true, false, true, false, false), "Live player may receive guarded input");
        check(!AutoWalkPolicy.mayControl(true, true, true, true, false, false), "An open screen releases automated movement");
        check(!AutoWalkPolicy.mayControl(true, true, false, false, false, false), "A dead player cannot be driven");
        check(!AutoWalkPolicy.mayControl(true, true, false, true, true, false), "Spectator input is not taken over");
        check(!AutoWalkPolicy.mayControl(true, true, false, true, false, true), "AI-owned input excludes AutoWalk");
    }

    private static void autoBreed() {
        check(AutoBreedPolicy.eligible(true, true, false, true, 9, 16, 0), "Eligible adult with matching food can be fed");
        check(!AutoBreedPolicy.eligible(false, true, false, true, 0, 16, 0), "Dead animals are rejected");
        check(!AutoBreedPolicy.eligible(true, false, false, true, 0, 16, 0), "Baby animals are rejected");
        check(!AutoBreedPolicy.eligible(true, true, true, true, 0, 16, 0), "Animals already in love are not clicked repeatedly");
        check(!AutoBreedPolicy.eligible(true, true, false, false, 0, 16, 0), "Food that does not match the animal is rejected");
        check(!AutoBreedPolicy.eligible(true, true, false, true, 17, 16, 0), "Animals outside the configured range are rejected");
        check(!AutoBreedPolicy.eligible(true, true, false, true, Double.NaN, 16, 0), "Invalid distances fail closed");
        check(!AutoBreedPolicy.eligible(true, true, false, true, 0, 16, 1), "Per-animal cooldown blocks duplicate interaction");
    }

    private static void storageEsp() {
        check(StorageESPPolicy.withinRange(64, 8), "Container inside render radius is eligible");
        check(StorageESPPolicy.withinRange(0, 0), "Zero-distance edge case is valid");
        check(!StorageESPPolicy.withinRange(65, 8), "Container outside render radius is culled");
        check(!StorageESPPolicy.withinRange(Double.NaN, 8), "Invalid distance is culled");
        check(!StorageESPPolicy.withinRange(1, Double.POSITIVE_INFINITY), "Unbounded render range is rejected");
        check(StorageESPPolicy.clampRadius(6, 12) == 6, "Valid scan radius is preserved");
        check(StorageESPPolicy.clampRadius(50, 12) == 12, "Scan radius is capped to the loaded-chunk budget");
        check(StorageESPPolicy.clampRadius(-4, 12) == 1, "Scan radius cannot collapse into invalid bounds");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        checks++;
    }
}
