package mc.basalt.client.system.modules.world;

import net.minecraft.world.InteractionHand;

/** Chooses the hand AutoFish should use without needlessly switching the hotbar. */
public final class AutoFishPolicy {
    private AutoFishPolicy() {
    }

    public static InteractionHand preferredHand(boolean mainHandHasRod, boolean offHandHasRod) {
        if (mainHandHasRod) {
            return InteractionHand.MAIN_HAND;
        }
        return offHandHasRod ? InteractionHand.OFF_HAND : null;
    }
}
