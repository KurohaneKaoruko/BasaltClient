package mc.basalt.client.ui.renderer;

/** Independent layout and hit geometry; shared by rendering and pointer dispatch. */
public record UiPanelLayout(float x, float y, float width, float height) {
    public static UiPanelLayout centered(float screenWidth, float screenHeight) {
        float width = Math.min(1060, Math.max(320, screenWidth - 40));
        float height = Math.min(656, Math.max(280, screenHeight - 40));
        return new UiPanelLayout((screenWidth - width) / 2, (screenHeight - height) / 2, width, height);
    }

    public float sidebarWidth() { return width < 800 ? 130 : 156; }
    public float contentX() { return x + sidebarWidth() + 22; }
    public float contentWidth() { return width - sidebarWidth() - 44; }
    public float top() { return y + 86; }
    public float bottom() { return y + height - 42; }
    public float listWidth() { return Math.max(200, Math.min(300, contentWidth() * 0.41f)); }
    public float detailX() { return contentX() + listWidth() + 20; }
    public float detailWidth() { return contentWidth() - listWidth() - 20; }

    public record Box(float x, float y, float width, float height) {
        public Box intersect(Box other) {
            float left = Math.max(x, other.x), top = Math.max(y, other.y);
            return new Box(left, top, Math.max(0, Math.min(x + width, other.x + other.width) - left),
                    Math.max(0, Math.min(y + height, other.y + other.height) - top));
        }

        public boolean isEmpty() { return width <= 0 || height <= 0; }

        public boolean contains(float px, float py) {
            return px >= x && px < x + width && py >= y && py < y + height;
        }
    }
}
