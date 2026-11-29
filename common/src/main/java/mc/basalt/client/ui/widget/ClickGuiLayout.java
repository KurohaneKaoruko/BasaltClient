package mc.basalt.client.ui.widget;

import java.util.ArrayList;
import java.util.List;

/** 按可用宽度排列分类卡片，并返回完整内容高度供滚动和点击使用。 */
public final class ClickGuiLayout {
    public static final int HEADER = 26;
    public static final int ROW = 21;
    public static final int GAP = 8;

    private ClickGuiLayout() {
    }

    public record Panel(int index, int x, int y, int width, int height) { }
    public record Layout(List<Panel> panels, int height) { }

    /** rows = -1 表示折叠的分类。 */
    public static Layout compute(int availableWidth, List<Integer> rows) {
        int columns = Math.max(1, Math.min(6, (availableWidth + GAP) / (140 + GAP)));
        int columnWidth = Math.max(1, (availableWidth - (columns - 1) * GAP) / columns);
        int[] bottoms = new int[columns];
        List<Panel> panels = new ArrayList<>();
        int height = 0;
        for (int index = 0; index < rows.size(); index++) {
            int column = 0;
            for (int candidate = 1; candidate < columns; candidate++) {
                if (bottoms[candidate] < bottoms[column]) {
                    column = candidate;
                }
            }
            int panelHeight = HEADER + (rows.get(index) < 0 ? 0 : Math.max(1, rows.get(index)) * ROW + 4);
            panels.add(new Panel(index, column * (columnWidth + GAP), bottoms[column], columnWidth, panelHeight));
            height = Math.max(height, bottoms[column] + panelHeight);
            bottoms[column] += panelHeight + GAP;
        }
        return new Layout(List.copyOf(panels), height);
    }
}
