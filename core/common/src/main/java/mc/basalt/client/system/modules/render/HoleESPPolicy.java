package mc.basalt.client.system.modules.render;

/** Pure bounds and block-shape decisions used by HoleESP. */
public final class HoleESPPolicy {
    public static final int MAX_RADIUS = 12;
    public static final int MAX_SCAN_CANDIDATES = 4096;
    public static final double MAX_RENDER_RANGE = 128.0;

    public enum HoleType {
        NONE,
        REGULAR,
        RESISTANT
    }

    private HoleESPPolicy() {
    }

    /** Invalid or negative radii disable scanning instead of expanding the search. */
    public static int clampRadius(int requested) {
        if (requested < 0) {
            return 0;
        }
        return Math.min(requested, MAX_RADIUS);
    }

    /** Bounds the number of candidate blocks examined in one scan. */
    public static int clampScanBudget(int requested) {
        if (requested <= 0) {
            return 0;
        }
        return Math.min(requested, MAX_SCAN_CANDIDATES);
    }

    public static boolean hasBudget(int examined, int budget) {
        return examined >= 0 && budget > 0 && examined < budget;
    }

    /** Horizontal offsets are circular; vertical search is independently bounded. */
    public static boolean withinScanRadius(int dx, int dy, int dz, int radius, int verticalRadius) {
        if (radius < 0 || verticalRadius < 0 || Math.abs((long) dy) > verticalRadius) {
            return false;
        }
        if (Math.abs((long) dx) > radius || Math.abs((long) dz) > radius) {
            return false;
        }
        long horizontalDistanceSqr = (long) dx * dx + (long) dz * dz;
        long radiusSqr = (long) radius * radius;
        return horizontalDistanceSqr <= radiusSqr;
    }

    /** Returns a hole type only when every required floor, wall and clearance check passes. */
    public static HoleType classify(boolean floorSolid,
            boolean northLower, boolean northUpper,
            boolean eastLower, boolean eastUpper,
            boolean southLower, boolean southUpper,
            boolean westLower, boolean westUpper,
            boolean feetClear, boolean headClear,
            boolean resistantSurround) {
        if (!floorSolid || !northLower || !northUpper || !eastLower || !eastUpper
                || !southLower || !southUpper || !westLower || !westUpper
                || !feetClear || !headClear) {
            return HoleType.NONE;
        }
        return resistantSurround ? HoleType.RESISTANT : HoleType.REGULAR;
    }

    public static boolean withinRange(double distanceSqr, double range) {
        if (!Double.isFinite(distanceSqr) || !Double.isFinite(range)
                || distanceSqr < 0.0 || range < 0.0 || range > MAX_RENDER_RANGE) {
            return false;
        }
        double rangeSqr = range * range;
        return Double.isFinite(rangeSqr) && distanceSqr <= rangeSqr;
    }
}
