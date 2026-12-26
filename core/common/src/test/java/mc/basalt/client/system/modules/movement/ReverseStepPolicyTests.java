package mc.basalt.client.system.modules.movement;

import java.util.OptionalDouble;

/** Standalone checks for ReverseStep eligibility and velocity rules. */
public final class ReverseStepPolicyTests {
    private static int checks;

    private ReverseStepPolicyTests() {
    }

    public static void main(String[] args) {
        eligibilityRequiresSafeDescent();
        everyUnsafeEnvironmentBlocksActivation();
        finiteInputsAreRequired();
        downwardImpulseIsBoundedAndFailClosed();
        System.out.println("ReverseStep policy checks passed: " + checks);
    }

    private static void eligibilityRequiresSafeDescent() {
        check(ReverseStepPolicy.shouldAccelerate(conditions(environment(null), false, true, 1.5, 1.5, 0.0)),
                "A descending player with a safe landing at the configured distance may accelerate");
        check(ReverseStepPolicy.shouldAccelerate(conditions(environment(null), false, true, 0.0, 1.5, -0.1)),
                "A safe landing directly below remains eligible");
        check(!ReverseStepPolicy.shouldAccelerate(conditions(environment(null), false, true, 1.51, 1.5, -0.1)),
                "A landing beyond the trigger distance is rejected");
        check(!ReverseStepPolicy.shouldAccelerate(conditions(environment(null), true, true, 0.5, 1.5, -0.1)),
                "Grounded movement never receives a downward impulse");
        check(!ReverseStepPolicy.shouldAccelerate(conditions(environment(null), false, true, 0.5, 1.5, 0.01)),
                "Upward movement is not treated as descent");
        check(!ReverseStepPolicy.shouldAccelerate(conditions(environment(null), false, false, 0.5, 1.5, -0.1)),
                "A missing safe landing surface always blocks activation");
        check(!ReverseStepPolicy.shouldAccelerate(conditions(environment(null), false, true, 0.5, 0.0, -0.1)),
                "A non-positive configured range is invalid");
    }

    private static void everyUnsafeEnvironmentBlocksActivation() {
        String[] blockers = {"missing-player", "missing-level", "screen", "dead", "spectator",
                "flight-module", "flying", "fall-flying", "no-physics", "vehicle", "water", "lava",
                "climbing", "swimming", "ai"};
        for (String blocker : blockers) {
            check(!ReverseStepPolicy.shouldAccelerate(
                            conditions(environment(blocker), false, true, 0.5, 1.5, -0.1)),
                    "Unsafe environment blocks acceleration: " + blocker);
        }
        check(!ReverseStepPolicy.shouldAccelerate(
                        conditions(environment(null), false, true, 0.5, 1.5, -0.1, false)),
                "A disabled module does not change movement");
    }

    private static void finiteInputsAreRequired() {
        check(!ReverseStepPolicy.shouldAccelerate(
                        conditions(environment(null), false, true, Double.NaN, 1.5, -0.1)),
                "NaN landing distances fail closed");
        check(!ReverseStepPolicy.shouldAccelerate(
                        conditions(environment(null), false, true, Double.POSITIVE_INFINITY, 1.5, -0.1)),
                "Infinite landing distances fail closed");
        check(!ReverseStepPolicy.shouldAccelerate(
                        conditions(environment(null), false, true, 0.5, Double.NaN, -0.1)),
                "NaN trigger distances fail closed");
        check(!ReverseStepPolicy.shouldAccelerate(
                        conditions(environment(null), false, true, 0.5, 1.5, Double.NEGATIVE_INFINITY)),
                "Non-finite vertical velocity fails closed");
        check(!ReverseStepPolicy.shouldAccelerate(null), "Missing conditions fail closed");
        check(!ReverseStepPolicy.shouldAccelerate(new ReverseStepPolicy.Conditions(
                        true, null, false, true, 0.5, 1.5, -0.1)),
                "Missing environment data fails closed");
    }

    private static void downwardImpulseIsBoundedAndFailClosed() {
        OptionalDouble result = ReverseStepPolicy.acceleratedVelocityY(-0.1, 0.2);
        check(result.isPresent() && closeTo(result.getAsDouble(), -0.3),
                "A valid impulse adds only the configured downward amount");
        result = ReverseStepPolicy.acceleratedVelocityY(0.0, 0.2);
        check(result.isPresent() && closeTo(result.getAsDouble(), -0.2),
                "Zero vertical speed receives a finite downward impulse");
        check(ReverseStepPolicy.acceleratedVelocityY(0.1, 0.2).isEmpty(),
                "Upward velocity cannot be reversed by the impulse helper");
        check(ReverseStepPolicy.acceleratedVelocityY(Double.NaN, 0.2).isEmpty(),
                "Non-finite velocity produces no impulse");
        check(ReverseStepPolicy.acceleratedVelocityY(-0.1, Double.POSITIVE_INFINITY).isEmpty(),
                "Non-finite configured impulse produces no change");
        check(ReverseStepPolicy.acceleratedVelocityY(-0.1, 0.0).isEmpty(),
                "A non-positive configured impulse produces no change");
    }

    private static ReverseStepPolicy.Conditions conditions(ReverseStepPolicy.Environment environment,
                                                            boolean grounded, boolean safeLanding,
                                                            double distance, double triggerDistance,
                                                            double velocityY) {
        return conditions(environment, grounded, safeLanding, distance, triggerDistance, velocityY, true);
    }

    private static ReverseStepPolicy.Conditions conditions(ReverseStepPolicy.Environment environment,
                                                            boolean grounded, boolean safeLanding,
                                                            double distance, double triggerDistance,
                                                            double velocityY, boolean enabled) {
        return new ReverseStepPolicy.Conditions(enabled, environment, grounded, safeLanding,
                distance, triggerDistance, velocityY);
    }

    private static ReverseStepPolicy.Environment environment(String blocker) {
        return new ReverseStepPolicy.Environment(
                !"missing-player".equals(blocker),
                !"missing-level".equals(blocker),
                "screen".equals(blocker),
                !"dead".equals(blocker),
                "spectator".equals(blocker),
                "flight-module".equals(blocker),
                "flying".equals(blocker),
                "fall-flying".equals(blocker),
                "no-physics".equals(blocker),
                "vehicle".equals(blocker),
                "water".equals(blocker),
                "lava".equals(blocker),
                "climbing".equals(blocker),
                "swimming".equals(blocker),
                "ai".equals(blocker));
    }

    private static boolean closeTo(double actual, double expected) {
        return Math.abs(actual - expected) < 1.0e-9;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        checks++;
    }
}
