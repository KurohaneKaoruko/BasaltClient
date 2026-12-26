package mc.basalt.client.system.modules.render;

/** Standalone checks for HoleESP's pure classification and bounds policy. */
public final class HoleESPPolicyTests {
    private static int checks;

    private HoleESPPolicyTests() {
    }

    public static void main(String[] args) {
        classification();
        scanBounds();
        renderRange();
        System.out.println("HoleESP policy checks passed: " + checks);
    }

    private static void classification() {
        check(classify(true, true, true, true, true, true, true, true, true, true, true, false)
                        == HoleESPPolicy.HoleType.REGULAR,
                "Complete floor, two-block walls and clearance classify as a regular hole");
        check(classify(true, true, true, true, true, true, true, true, true, true, true, true)
                        == HoleESPPolicy.HoleType.RESISTANT,
                "A fully resistant surround is distinguished");
        check(classify(false, true, true, true, true, true, true, true, true, true, true, true)
                        == HoleESPPolicy.HoleType.NONE,
                "A missing floor fails closed");
        check(classify(true, true, true, true, true, true, false, true, true, true, true, false)
                        == HoleESPPolicy.HoleType.NONE,
                "An incomplete lower wall fails closed");
        check(classify(true, true, true, true, true, true, true, true, true, false, true, false)
                        == HoleESPPolicy.HoleType.NONE,
                "Blocked foot clearance fails closed");
        check(classify(true, true, true, true, true, true, true, true, true, true, false, false)
                        == HoleESPPolicy.HoleType.NONE,
                "Blocked head clearance fails closed");
    }

    private static HoleESPPolicy.HoleType classify(boolean floor,
            boolean northLower, boolean northUpper, boolean eastLower, boolean eastUpper,
            boolean southLower, boolean southUpper, boolean westLower, boolean westUpper,
            boolean feet, boolean head, boolean resistant) {
        return HoleESPPolicy.classify(floor, northLower, northUpper, eastLower, eastUpper,
                southLower, southUpper, westLower, westUpper, feet, head, resistant);
    }

    private static void scanBounds() {
        check(HoleESPPolicy.clampRadius(8) == 8 && HoleESPPolicy.clampRadius(99) == HoleESPPolicy.MAX_RADIUS,
                "Scan radius is capped");
        check(HoleESPPolicy.clampRadius(-1) == 0, "Negative scan radius disables scanning");
        check(HoleESPPolicy.clampScanBudget(1024) == 1024
                        && HoleESPPolicy.clampScanBudget(Integer.MAX_VALUE) == HoleESPPolicy.MAX_SCAN_CANDIDATES,
                "Scan candidate budget is capped");
        check(HoleESPPolicy.clampScanBudget(0) == 0 && HoleESPPolicy.clampScanBudget(-1) == 0,
                "Nonpositive scan budget fails closed");
        check(HoleESPPolicy.hasBudget(0, 1) && !HoleESPPolicy.hasBudget(1, 1)
                        && !HoleESPPolicy.hasBudget(-1, 10) && !HoleESPPolicy.hasBudget(0, 0),
                "Budget check rejects exhausted and malformed counters");
        check(HoleESPPolicy.withinScanRadius(3, 3, 4, 5, 3), "Inclusive horizontal and vertical bounds pass");
        check(!HoleESPPolicy.withinScanRadius(4, 0, 4, 5, 3), "Offsets outside the horizontal circle fail");
        check(!HoleESPPolicy.withinScanRadius(0, 4, 0, 5, 3), "Offsets outside vertical bounds fail");
        check(!HoleESPPolicy.withinScanRadius(Integer.MIN_VALUE, 0, 0, 5, 3),
                "Extreme malformed offsets fail without integer overflow");
        check(!HoleESPPolicy.withinScanRadius(Integer.MIN_VALUE, 0, Integer.MIN_VALUE, 5, 3),
                "Two extreme malformed offsets cannot overflow the distance calculation");
        check(!HoleESPPolicy.withinScanRadius(0, 0, 0, -1, 3), "Negative radius fails closed");
    }

    private static void renderRange() {
        check(HoleESPPolicy.withinRange(25.0, 5.0), "Points on the render boundary are included");
        check(!HoleESPPolicy.withinRange(25.01, 5.0), "Points beyond render range are excluded");
        check(!HoleESPPolicy.withinRange(-1.0, 5.0) && !HoleESPPolicy.withinRange(1.0, -1.0),
                "Negative distances and ranges fail closed");
        check(!HoleESPPolicy.withinRange(Double.NaN, 5.0)
                        && !HoleESPPolicy.withinRange(1.0, Double.NaN)
                        && !HoleESPPolicy.withinRange(Double.POSITIVE_INFINITY, 5.0),
                "Non-finite distance or range fails closed");
        check(!HoleESPPolicy.withinRange(1.0, HoleESPPolicy.MAX_RENDER_RANGE + 1.0),
                "Malformed over-limit render distance fails closed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        checks++;
    }
}
