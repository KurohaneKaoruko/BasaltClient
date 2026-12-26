package mc.basalt.client.system.modules.player;

/** Pure decision helpers for AutoMend's targeting and temporary hotbar selection. */
public final class AutoMendPolicy {
    private AutoMendPolicy() {
    }

    public record Conditions(boolean playerReady, boolean alive, boolean spectator, boolean inVehicle,
                             boolean screenOpen, boolean usingItem, boolean useKeyDown, boolean aiOwnsInput,
                             boolean damagedMendingItem, boolean bottleAvailable, int cooldownTicks) {
    }

    public static boolean mayThrow(Conditions conditions) {
        return conditions != null && conditions.playerReady() && conditions.alive() && !conditions.spectator()
                && !conditions.inVehicle() && !conditions.screenOpen() && !conditions.usingItem()
                && !conditions.useKeyDown() && !conditions.aiOwnsInput() && conditions.damagedMendingItem()
                && conditions.bottleAvailable() && conditions.cooldownTicks() <= 0;
    }

    /** The threshold is the maximum remaining-durability percentage at which repair is requested. */
    public static boolean isEligibleMendingItem(boolean hasMending, int damage, int maximumDamage,
                                                 int thresholdPercent) {
        int boundedThreshold = Math.max(0, Math.min(100, thresholdPercent));
        if (!hasMending || maximumDamage <= 0 || damage <= 0 || damage > maximumDamage) {
            return false;
        }
        long remaining = (long) maximumDamage - damage;
        return remaining * 100L <= (long) maximumDamage * boundedThreshold;
    }

    /**
     * A bottle is thrown from the main hand. Main-hand gear only remains a target when no hotbar
     * switch is needed; offhand and armor stay equipped while selecting the bottle.
     */
    public static boolean hasTargetAfterBottleSelection(boolean mainHandEligible, boolean offhandEligible,
                                                        boolean armorEligible, boolean bottleAlreadySelected) {
        return offhandEligible || armorEligible || mainHandEligible && bottleAlreadySelected;
    }

    /** Returns a hotbar index, preferring the current slot to avoid an unnecessary selection change. */
    public static int findBottleSlot(boolean[] bottleSlots, int selectedSlot) {
        if (bottleSlots == null || bottleSlots.length < 9) {
            return -1;
        }
        if (selectedSlot >= 0 && selectedSlot < 9 && bottleSlots[selectedSlot]) {
            return selectedSlot;
        }
        for (int slot = 0; slot < 9; slot++) {
            if (bottleSlots[slot]) {
                return slot;
            }
        }
        return -1;
    }

    /** Never restore across a world transition or after the user has selected a different slot. */
    public static boolean shouldRestoreSelection(boolean sameWorld, int currentSlot,
                                                  int temporarySlot, int originalSlot) {
        return sameWorld && currentSlot >= 0 && currentSlot < 9
                && temporarySlot >= 0 && temporarySlot < 9
                && originalSlot >= 0 && originalSlot < 9
                && currentSlot == temporarySlot;
    }
}
