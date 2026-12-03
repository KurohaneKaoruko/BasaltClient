package mc.basalt.client.ui.widget;

import java.util.ArrayList;
import java.util.List;

/** Compact horizontal category panes and their clipped module rows. */
public final class ClickGuiLayout {
    public static final int NAV_HEIGHT = 23;
    public static final int SEARCH_HEIGHT = 23;
    public static final int PANE_HEADER_HEIGHT = 22;
    public static final int ROW_HEIGHT = 20;
    public static final int PANE_GAP = 10;
    public static final int MIN_PANE_WIDTH = 112;
    public static final int MAX_PANE_WIDTH = 240;
    public static final int HORIZONTAL_MARGIN = 10;
    public static final int NAV_GAP = 3;
    public static final int NAV_BUTTONS = 5;

    private ClickGuiLayout() {
    }

    public record Frame(int width, int height, int navX, int navWidth, int navY,
                        int searchX, int searchY,
                        int searchWidth, int filterX, int filterWidth,
                        int contentTop, int contentBottom) {
        public boolean containsContent(double x, double y) {
            return x >= HORIZONTAL_MARGIN && x < width - HORIZONTAL_MARGIN
                    && y >= contentTop && y < contentBottom;
        }
    }

    public record Pane(int index, int x, int y, int width, int height) {
        public boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
        }
    }

    public record Row(int index, int x, int y, int width, int height) {
    }

    public record Panes(List<Pane> panes, int paneWidth, int maxHorizontalScroll) {
    }

    public record Scrollbar(int x, int y, int width, int thumbX, int thumbWidth, int maxScroll) {
        public boolean contains(double mouseX, double mouseY) {
            return maxScroll > 0 && mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + 7;
        }

        public int scrollAt(double mouseX) {
            int travel = width - thumbWidth;
            if (travel <= 0) return 0;
            double fraction = (mouseX - x - thumbWidth / 2.0) / travel;
            return (int) Math.round(Math.max(0, Math.min(1, fraction)) * maxScroll);
        }
    }

    public static Frame frame(int screenWidth, int screenHeight) {
        int width = Math.max(1, screenWidth);
        int height = Math.max(1, screenHeight);
        int availableWidth = Math.max(1, width - HORIZONTAL_MARGIN * 2);
        int idealNavWidth = NAV_BUTTONS * 68 + (NAV_BUTTONS - 1) * NAV_GAP;
        boolean inlineToolbar = availableWidth >= 600;
        int navWidth = Math.min(idealNavWidth, availableWidth);
        int navX;
        int searchX;
        int searchY;
        int searchWidth;
        int filterWidth;
        int contentTop;
        if (inlineToolbar) {
            int toolbarGap = 8;
            navWidth = Math.min(navWidth, Math.max(1, (availableWidth - 180) * 2 / 3));
            int searchGroupWidth = Math.max(1, availableWidth - navWidth - toolbarGap);
            filterWidth = Math.min(82, Math.max(54, searchGroupWidth / 5));
            int searchGap = 6;
            searchWidth = Math.max(1, searchGroupWidth - filterWidth - searchGap);
            navX = HORIZONTAL_MARGIN;
            searchX = navX + navWidth + toolbarGap;
            searchY = 7;
            contentTop = 42;
        } else {
            navWidth = Math.min(navWidth, availableWidth);
            navX = (width - navWidth) / 2;
            int totalSearchWidth = Math.min(310, availableWidth);
            filterWidth = Math.min(70, Math.max(1, totalSearchWidth / 4));
            int searchGap = Math.min(6, Math.max(0, totalSearchWidth - filterWidth - 1));
            searchWidth = Math.max(1, totalSearchWidth - filterWidth - searchGap);
            searchX = (width - totalSearchWidth) / 2;
            searchY = 34;
            contentTop = 68;
        }
        int navY = 7;
        int contentBottom = Math.max(contentTop + 1, height - 18);
        return new Frame(width, height, navX, navWidth, navY, searchX, searchY, searchWidth,
                searchX + searchWidth + 6, filterWidth, contentTop, contentBottom);
    }

    public static Panes panes(Frame frame, List<Integer> itemCounts, List<Boolean> collapsed,
                              int horizontalScroll) {
        int count = itemCounts.size();
        int viewportWidth = Math.max(1, frame.width() - HORIZONTAL_MARGIN * 2);
        int columns = count == 0 ? 0 : Math.max(1, Math.min(count,
                (viewportWidth + PANE_GAP) / (MIN_PANE_WIDTH + PANE_GAP)));
        int paneWidth = columns == 0 ? 0 : Math.max(1, Math.min(MAX_PANE_WIDTH,
                (viewportWidth - (columns - 1) * PANE_GAP) / columns));
        int totalWidth = count == 0 ? 0 : count * (paneWidth + PANE_GAP) - PANE_GAP;
        int maxScroll = Math.max(0, totalWidth - viewportWidth);
        int scroll = Math.max(0, Math.min(horizontalScroll, maxScroll));
        int availableHeight = Math.max(1, frame.contentBottom() - frame.contentTop());
        List<Pane> panes = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            boolean isCollapsed = index < collapsed.size() && collapsed.get(index);
            int visibleRows = Math.max(1, itemCounts.get(index));
            int contentHeight = PANE_HEADER_HEIGHT
                    + (isCollapsed ? 0 : visibleRows * ROW_HEIGHT);
            int paneHeight = Math.min(availableHeight, contentHeight);
            panes.add(new Pane(index,
                    HORIZONTAL_MARGIN + Math.max(0, viewportWidth - totalWidth) / 2
                            + index * (paneWidth + PANE_GAP) - scroll,
                    frame.contentTop(), paneWidth, paneHeight));
        }
        return new Panes(List.copyOf(panes), paneWidth, maxScroll);
    }

    public static List<Row> rows(Pane pane, int itemCount, int scrollOffset) {
        int count = Math.max(0, itemCount);
        int scroll = Math.max(0, Math.min(scrollOffset, maxVerticalScroll(pane.height(), count)));
        List<Row> rows = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            rows.add(new Row(index, pane.x() + 3,
                    pane.y() + PANE_HEADER_HEIGHT + index * ROW_HEIGHT - scroll,
                    Math.max(1, pane.width() - 6), ROW_HEIGHT));
        }
        return List.copyOf(rows);
    }

    public static int rowAt(Frame frame, Pane pane, int itemCount, int scrollOffset,
                            double x, double y) {
        if (!frame.containsContent(x, y) || !pane.contains(x, y)
                || y < pane.y() + PANE_HEADER_HEIGHT
                || x < pane.x() + 3 || x >= pane.x() + pane.width() - 3) {
            return -1;
        }
        int scroll = Math.max(0, Math.min(scrollOffset, maxVerticalScroll(pane.height(), itemCount)));
        int index = (int) ((y - pane.y() - PANE_HEADER_HEIGHT + scroll) / ROW_HEIGHT);
        return index >= 0 && index < itemCount ? index : -1;
    }

    public static Scrollbar horizontalScrollbar(Frame frame, Panes panes, int scrollOffset) {
        int width = Math.max(1, frame.width() - HORIZONTAL_MARGIN * 2);
        int contentWidth = width + panes.maxHorizontalScroll();
        int thumbWidth = Math.min(width, Math.max(18, (int) ((long) width * width / contentWidth)));
        int scroll = Math.max(0, Math.min(scrollOffset, panes.maxHorizontalScroll()));
        int thumbX = HORIZONTAL_MARGIN + (panes.maxHorizontalScroll() == 0 ? 0
                : (int) ((long) (width - thumbWidth) * scroll / panes.maxHorizontalScroll()));
        return new Scrollbar(HORIZONTAL_MARGIN, frame.contentBottom() + 4, width,
                thumbX, thumbWidth, panes.maxHorizontalScroll());
    }

    public static int maxVerticalScroll(int paneHeight, int itemCount) {
        int count = Math.max(0, itemCount);
        int contentHeight = PANE_HEADER_HEIGHT + count * ROW_HEIGHT;
        return Math.max(0, contentHeight - Math.max(0, paneHeight));
    }
}
