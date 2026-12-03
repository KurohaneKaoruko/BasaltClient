package mc.basalt.client.system.modules.render;

/** Pure environment check shared by the render hooks and regression tests. */
public final class FluidVisionPolicy {
    private FluidVisionPolicy() {
    }

    public static boolean shouldClearView(boolean enabled, boolean cameraInFluid,
                                          boolean cameraInsideNonSolidBlock) {
        return enabled && (cameraInFluid || cameraInsideNonSolidBlock);
    }
}
