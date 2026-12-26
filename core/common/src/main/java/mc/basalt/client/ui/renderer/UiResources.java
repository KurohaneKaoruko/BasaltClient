package mc.basalt.client.ui.renderer;

/** Shared resources for Basalt's menus and HUD; accessed on the render thread. */
public final class UiResources {
    private static UiCanvas canvas;
    private static UiFont font;

    private UiResources() { }

    public static UiCanvas canvas() {
        if (canvas == null) canvas = new UiCanvas();
        return canvas;
    }

    public static UiFont font() {
        if (font == null) font = new UiFont();
        return font;
    }

    public static void close() {
        if (canvas != null) canvas.close();
        if (font != null) font.close();
        canvas = null;
        font = null;
    }
}
