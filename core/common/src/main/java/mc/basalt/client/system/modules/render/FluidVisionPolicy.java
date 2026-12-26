package mc.basalt.client.system.modules.render;

/** Pure environment check shared by the render hooks and regression tests. */
public final class FluidVisionPolicy {
    private FluidVisionPolicy() {
    }

    public static boolean shouldClearView(boolean enabled, boolean cameraInFluid,
                                          boolean cameraInsideNonSolidBlock) {
        return enabled && (cameraInFluid || cameraInsideNonSolidBlock);
    }

    /** Clear loaded terrain without shortening an existing vanilla or modded fog distance. */
    public static FogRange clearFog(float viewDistance, float currentStart, float currentEnd) {
        float start = Math.max(viewDistance, currentStart);
        return new FogRange(start, Math.max(start + 16.0f, currentEnd));
    }

    public record FogRange(float start, float end) { }
}
