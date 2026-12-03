package mc.basalt.client.system.modules.player;

/** Standalone checks for AutoMend's side-effect-free policy helpers. */
public final class AutoMendPolicyTests {
    private static int checks;

    private AutoMendPolicyTests() {
    }

    public static void main(String[] args) {
        repairThreshold();
        targetAfterBottleSelection();
        actionGates();
        bottleSelection();
        selectionRestore();
        System.out.println("AutoMend policy checks passed: " + checks);
    }

    private static void repairThreshold() {
        check(!AutoMendPolicy.isEligibleMendingItem(false, 90, 100, 80),
                "Items without Mending are never repair targets");
        check(!AutoMendPolicy.isEligibleMendingItem(true, 0, 100, 80),
                "Undamaged equipment does not trigger bottle use");
        check(!AutoMendPolicy.isEligibleMendingItem(true, 19, 100, 80),
                "Items above the remaining-durability threshold do not trigger");
        check(AutoMendPolicy.isEligibleMendingItem(true, 20, 100, 80),
                "An item exactly at the threshold is eligible");
        check(AutoMendPolicy.isEligibleMendingItem(true, 21, 100, 80),
                "An item at or below the threshold becomes eligible");
        check(!AutoMendPolicy.isEligibleMendingItem(true, 1, 0, 100),
                "Unbreakable items are not repair targets");
        check(!AutoMendPolicy.isEligibleMendingItem(true, 101, 100, 100),
                "Invalid damage values fail closed");
        check(AutoMendPolicy.isEligibleMendingItem(true, 100, 100, -1),
                "Out-of-range thresholds clamp to zero");
        check(AutoMendPolicy.isEligibleMendingItem(true, 100, 100, 100),
                "A fully damaged item is eligible at the maximum threshold");
    }

    private static void actionGates() {
        AutoMendPolicy.Conditions ready = new AutoMendPolicy.Conditions(
                true, true, false, false, false, false, false, false, true, true, 0);
        check(AutoMendPolicy.mayThrow(ready), "A ready player with a target and bottle may throw");
        check(!AutoMendPolicy.mayThrow(null), "Missing state fails closed");
        check(!AutoMendPolicy.mayThrow(with(ready, false, -1)), "Missing player context blocks action");
        check(!AutoMendPolicy.mayThrow(with(ready, false, 0)), "Dead player blocks action");
        check(!AutoMendPolicy.mayThrow(with(ready, true, 1)), "Spectator blocks action");
        check(!AutoMendPolicy.mayThrow(with(ready, true, 2)), "Vehicle passenger blocks action");
        check(!AutoMendPolicy.mayThrow(with(ready, true, 3)), "An open screen blocks action");
        check(!AutoMendPolicy.mayThrow(with(ready, true, 4)), "Existing item use blocks action");
        check(!AutoMendPolicy.mayThrow(with(ready, true, 5)), "A held use key blocks action");
        check(!AutoMendPolicy.mayThrow(with(ready, true, 6)), "AI-owned input blocks action");
        check(!AutoMendPolicy.mayThrow(with(ready, false, 7)), "No damaged Mending equipment blocks action");
        check(!AutoMendPolicy.mayThrow(with(ready, false, 8)), "No bottle blocks action");
        check(!AutoMendPolicy.mayThrow(with(ready, false, 9)), "Active cooldown blocks action");
    }

    private static void targetAfterBottleSelection() {
        check(!AutoMendPolicy.hasTargetAfterBottleSelection(true, false, false, false),
                "Main-hand-only gear is not a target when switching to a bottle unequips it");
        check(AutoMendPolicy.hasTargetAfterBottleSelection(true, false, false, true),
                "A main-hand target counts only when the bottle is already selected");
        check(AutoMendPolicy.hasTargetAfterBottleSelection(false, true, false, false),
                "Offhand Mending gear remains equipped while using a main-hand bottle");
        check(AutoMendPolicy.hasTargetAfterBottleSelection(false, false, true, false),
                "Armor Mending gear remains equipped while using a main-hand bottle");
    }

    private static AutoMendPolicy.Conditions with(AutoMendPolicy.Conditions value, boolean replacement, int field) {
        return new AutoMendPolicy.Conditions(
                field == -1 ? replacement : value.playerReady(),
                field == 0 ? replacement : value.alive(),
                field == 1 ? replacement : value.spectator(),
                field == 2 ? replacement : value.inVehicle(),
                field == 3 ? replacement : value.screenOpen(),
                field == 4 ? replacement : value.usingItem(),
                field == 5 ? replacement : value.useKeyDown(),
                field == 6 ? replacement : value.aiOwnsInput(),
                field == 7 ? replacement : value.damagedMendingItem(),
                field == 8 ? replacement : value.bottleAvailable(),
                field == 9 ? (replacement ? 0 : 1) : value.cooldownTicks());
    }

    private static void bottleSelection() {
        boolean[] slots = new boolean[9];
        check(AutoMendPolicy.findBottleSlot(slots, 4) == -1, "Missing bottles return no slot");
        slots[6] = true;
        slots[2] = true;
        check(AutoMendPolicy.findBottleSlot(slots, 6) == 6, "Keep the current selection when it is a bottle");
        check(AutoMendPolicy.findBottleSlot(slots, 4) == 2, "Choose the first available bottle otherwise");
        check(AutoMendPolicy.findBottleSlot(slots, -1) == 2, "Invalid current slots do not break selection");
        check(AutoMendPolicy.findBottleSlot(new boolean[2], 0) == -1, "Malformed inventory input fails closed");
        check(AutoMendPolicy.findBottleSlot(null, 0) == -1, "Null inventory input fails closed");
        boolean[] oversized = new boolean[10];
        oversized[9] = true;
        check(AutoMendPolicy.findBottleSlot(oversized, 9) == -1,
                "Bottle selection never returns an index outside the hotbar");
    }

    private static void selectionRestore() {
        check(AutoMendPolicy.shouldRestoreSelection(true, 2, 2, 5),
                "Restore the saved slot while the temporary selection is still active");
        check(!AutoMendPolicy.shouldRestoreSelection(true, 4, 2, 5),
                "Respect a user-selected replacement slot");
        check(!AutoMendPolicy.shouldRestoreSelection(false, 2, 2, 5),
                "Never restore a selection across a world transition");
        check(!AutoMendPolicy.shouldRestoreSelection(true, 2, 2, -1),
                "Invalid saved selections fail closed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        checks++;
    }
}
