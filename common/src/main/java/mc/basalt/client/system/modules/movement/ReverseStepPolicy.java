package mc.basalt.client.system.modules.movement;

import java.util.OptionalDouble;

/** Pure eligibility and vertical-velocity rules for ReverseStep. */
public final class ReverseStepPolicy {
    private ReverseStepPolicy() {
    }

    public record Environment(
            boolean hasPlayer,
            boolean hasLevel,
            boolean screenOpen,
            boolean alive,
            boolean spectator,
            boolean flightModuleEnabled,
            boolean flying,
            boolean fallFlying,
            boolean noPhysics,
            boolean inVehicle,
            boolean inWater,
            boolean inLava,
            boolean climbing,
            boolean swimming,
            boolean aiOwnsMovement) {
    }

    public record Conditions(
            boolean enabled,
            Environment environment,
            boolean grounded,
            boolean safeLanding,
            double landingDistance,
            double triggerDistance,
            double verticalVelocity) {
    }

    public static boolean shouldAccelerate(Conditions conditions) {
        if (conditions == null || conditions.environment() == null) {
            return false;
        }

        Environment environment = conditions.environment();
        if (!Double.isFinite(conditions.landingDistance())
                || !Double.isFinite(conditions.triggerDistance())
                || !Double.isFinite(conditions.verticalVelocity())) {
            return false;
        }

        return conditions.enabled()
                && environment.hasPlayer()
                && environment.hasLevel()
                && !environment.screenOpen()
                && environment.alive()
                && !environment.spectator()
                && !environment.flightModuleEnabled()
                && !environment.flying()
                && !environment.fallFlying()
                && !environment.noPhysics()
                && !environment.inVehicle()
                && !environment.inWater()
                && !environment.inLava()
                && !environment.climbing()
                && !environment.swimming()
                && !environment.aiOwnsMovement()
                && !conditions.grounded()
                && conditions.verticalVelocity() <= 0.0
                && conditions.safeLanding()
                && conditions.landingDistance() >= 0.0
                && conditions.triggerDistance() > 0.0
                && conditions.landingDistance() <= conditions.triggerDistance();
    }

    /** Adds one bounded downward impulse; unsafe or non-finite values produce no change. */
    public static OptionalDouble acceleratedVelocityY(double currentVelocityY, double maxAddedDownwardSpeed) {
        if (!Double.isFinite(currentVelocityY)
                || !Double.isFinite(maxAddedDownwardSpeed)
                || currentVelocityY > 0.0
                || maxAddedDownwardSpeed <= 0.0) {
            return OptionalDouble.empty();
        }

        double acceleratedVelocity = currentVelocityY - maxAddedDownwardSpeed;
        if (!Double.isFinite(acceleratedVelocity) || acceleratedVelocity >= currentVelocityY) {
            return OptionalDouble.empty();
        }
        return OptionalDouble.of(acceleratedVelocity);
    }
}
