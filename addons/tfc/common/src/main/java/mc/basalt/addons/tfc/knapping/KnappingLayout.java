package mc.basalt.addons.tfc.knapping;

/** Rendering and input share these rectangles, in native GUI coordinates. */
public record KnappingLayout(Rect panel, Rect search, Rect previous, Rect next, Rect start, Rect close,
        int rows, int rowsTop, boolean compact) {
    public record Rect(int x, int y, int width, int height) {
        public boolean contains(double px, double py) {
            return px >= x && py >= y && px < x + width && py < y + height;
        }
    }

    public static KnappingLayout of(int screenWidth, int screenHeight) {
        int width = Math.min(360, Math.max(0, screenWidth - 8));
        int height = Math.min(284, Math.max(0, screenHeight - 8));
        int x = (screenWidth - width) / 2, y = (screenHeight - height) / 2;
        Rect panel = new Rect(x, y, width, height);
        boolean compact = width < 190 || height < 164;
        if (compact) {
            Rect empty = new Rect(x, y, 0, 0);
            return new KnappingLayout(panel, empty, empty, empty, empty, empty, 0, y, true);
        }
        int rows = Math.max(1, (height - 164) / 21);
        int top = y + 47, pager = top + rows * 21 + 3;
        return new KnappingLayout(panel, new Rect(x + 8, y + 24, width - 16, 18),
                new Rect(x + 8, pager, 32, 18), new Rect(x + width - 40, pager, 32, 18),
                new Rect(x + 8, y + height - 30, width - 76, 22),
                new Rect(x + width - 60, y + height - 30, 52, 22), rows, top, false);
    }

    public Rect row(int index) {
        if (index < 0 || index >= rows) throw new IllegalArgumentException("Invalid visible row");
        return new Rect(panel.x() + 8, rowsTop + 21 * index, panel.width() - 16, 20);
    }

    public static Rect helper(int guiLeft, int guiTop) { return new Rect(guiLeft + 112, guiTop + 72, 58, 18); }

    public Rect less() { return new Rect(panel.x() + 8, start.y() - 23, 22, 18); }
    public Rect more() { return new Rect(panel.x() + 72, start.y() - 23, 22, 18); }
    public boolean shortDetails() { return start.y() - previous.y() < 83; }
}
