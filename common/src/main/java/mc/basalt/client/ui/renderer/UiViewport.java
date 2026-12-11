package mc.basalt.client.ui.renderer;

/** UI coordinates follow window pixels and OS density, independently of Minecraft's GUI scale. */
public record UiViewport(int pixelWidth, int pixelHeight, float density) {
    public static final float INTERFACE_BASE_SCALE = 1.4f;

    public static UiViewport forInterface(int pixelWidth, int pixelHeight, int windowWidth, float relativeScale) {
        float dpi = Math.max(1f, pixelWidth / (float) Math.max(1, windowWidth));
        float windowScale = Math.min(pixelWidth / dpi / 1920f, pixelHeight / dpi / 1080f);
        return fitted(pixelWidth, pixelHeight, dpi * INTERFACE_BASE_SCALE * relativeScale * windowScale);
    }

    public static UiViewport of(int pixelWidth, int pixelHeight, int windowWidth, float userScale) {
        float dpi = Math.max(1f, pixelWidth / (float) Math.max(1, windowWidth));
        return fitted(pixelWidth, pixelHeight, dpi * Math.max(0.65f, Math.min(1.75f, userScale)));
    }

    private static UiViewport fitted(int pixelWidth, int pixelHeight, float density) {
        // Preserve usable controls when the window is small or a large reading size was saved.
        density = Math.max(0.1f, Math.min(density, Math.min(pixelWidth / 760f, pixelHeight / 500f)));
        return new UiViewport(Math.max(1, pixelWidth), Math.max(1, pixelHeight), density);
    }

    public float width() { return pixelWidth / density; }
    public float height() { return pixelHeight / density; }
    public float pointerX(double scaledX, int gameWidth) { return (float) (scaledX * width() / Math.max(1, gameWidth)); }
    public float pointerY(double scaledY, int gameHeight) { return (float) (scaledY * height() / Math.max(1, gameHeight)); }

    public static float approach(float current, float target, float elapsedSeconds) {
        return target + (current - target) * (float) Math.exp(-18 * Math.max(0, Math.min(0.1f, elapsedSeconds)));
    }
}
