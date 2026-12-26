package mc.basalt.client.system.modules.render;

/** Pure bounds used by StorageESP and regression checks. */
public final class StorageESPPolicy {
    private StorageESPPolicy() {
    }

    public static boolean withinRange(double distanceSqr, double range) {
        return Double.isFinite(distanceSqr) && Double.isFinite(range)
                && distanceSqr >= 0 && range >= 0 && distanceSqr <= range * range;
    }

    public static int clampRadius(int radius, int maximum) {
        return Math.max(1, Math.min(Math.max(1, maximum), radius));
    }
}
