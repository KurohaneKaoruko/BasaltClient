package mc.basalt.client.ui.renderer;

/** One independent panel per category; small windows scroll horizontally without shrinking text. */
public record UiCategoryLayout(float x, float y, float width, float height, float panelWidth, float totalWidth, float scroll) {
    public static UiCategoryLayout of(float screenWidth, float screenHeight, int categories, float scroll) {
        float width = Math.min(1490, screenWidth - 36);
        float panel = Math.max(170, (width - Math.max(0, categories - 1) * 10) / Math.max(1, categories));
        float total = panel * categories + Math.max(0, categories - 1) * 10;
        float height = Math.min(850, screenHeight - 120);
        float y = Math.max(16, (screenHeight - height - 78) / 2);
        return new UiCategoryLayout((screenWidth - width) / 2, y, width, height, panel, total,
                Math.max(0, Math.min(scroll, Math.max(0, total - width))));
    }

    public float panelX(int index) { return x + index * (panelWidth + 10) - scroll; }
    public float panelTop() { return y + 68; }
    public float panelHeight(int rows, boolean collapsed) { return collapsed ? 38 : Math.min(height, 43 + rows * 26); }
}
