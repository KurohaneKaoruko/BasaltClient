package mc.basalt.client.system.modules.render;

/** Shared bounded scan constants and center-first ordering, independent of the chunk renderer. */
public final class XRayScanPolicy {
    public static final int MAX_CACHED_ORES = 2048;
    private XRayScanPolicy() { }

    public static boolean cullsTerrain(String mode) {
        return "自动兼容".equals(mode) || "原版剔除".equals(mode);
    }

    public static int centeredOffset(int index) {
        return index == 0 ? 0 : (index % 2 == 1 ? 1 : -1) * ((index + 1) / 2);
    }
}
