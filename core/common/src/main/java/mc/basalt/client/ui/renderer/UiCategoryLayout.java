package mc.basalt.client.ui.renderer;

/** Whole-column pagination; each category keeps its own vertical scroll without shrinking text. */
public record UiCategoryLayout(float x, float y, float width, float height, float panelWidth, float totalWidth, float scroll) {
    public record Pagination(UiCategoryLayout layout, int page, int pages, int first, int end) { }

    /** Whole columns only: the last page never leaves an offscreen half-column to discover. */
    public static Pagination paged(float screenWidth, float screenHeight, int sections, int requestedPage) {
        float width = Math.max(170, Math.min(1490, screenWidth - 36));
        int capacity = Math.max(1, Math.min(6, (int) ((width + 10) / 180)));
        int count = Math.max(0, sections);
        int pages = Math.max(1, (count + capacity - 1) / capacity);
        int page = Math.max(0, Math.min(requestedPage, pages - 1));
        return new Pagination(of(screenWidth, screenHeight, capacity, 0), page, pages,
                page * capacity, Math.min(count, (page + 1) * capacity));
    }

    public static UiCategoryLayout of(float screenWidth, float screenHeight, int categories, float scroll) {
        float width = Math.min(1490, screenWidth - 36);
        float panel = Math.max(170, (width - Math.max(0, categories - 1) * 10) / Math.max(1, categories));
        float total = panel * categories + Math.max(0, categories - 1) * 10;
        float height = Math.min(850, screenHeight - (width < 1000 ? 154 : 120));
        float y = Math.max(16, (screenHeight - height - 78) / 2);
        height = Math.min(height, screenHeight - y - (width < 1000 ? 102 : 68) - 42);
        return new UiCategoryLayout((screenWidth - width) / 2, y, width, height, panel, total,
                Math.max(0, Math.min(scroll, Math.max(0, total - width))));
    }

    public float panelX(int index) { return x + index * (panelWidth + 10) - scroll; }
    public float panelTop() { return y + (width < 1000 ? 102 : 68); }
    public float panelHeight(int rows, boolean collapsed) { return collapsed ? 38 : Math.min(height, 43 + rows * 26); }
}
