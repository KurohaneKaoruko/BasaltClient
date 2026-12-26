package mc.basalt.addons.tfc.knapping;

import java.util.List;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.Map;
import mc.basalt.addons.tfc.KnappingHelper;
import mc.basalt.client.ui.theme.Lang;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** In-place picker: the native menu remains open, and only this modal consumes input. */
public final class KnappingOverlay {
    private static final int TEXT = 0xFF404040, MUTED = 0xFF606060, ACCENT = 0xFF17654E;
    private final Minecraft mc = Minecraft.getInstance();
    private final KnappingHelper helper;
    private boolean open;
    private int page;
    private EditBox search;
    private final Map<KnappingLayout.Rect, Button> buttons = new LinkedHashMap<>();

    public KnappingOverlay(KnappingHelper helper) { this.helper = helper; }
    public boolean open() { return open; }
    public void close() { open = false; }
    public void reset() { open = false; page = 0; search = null; buttons.clear(); }

    private KnappingLayout layout() { return KnappingLayout.of(mc.screen.width, mc.screen.height); }

    private void ensureSearch(KnappingLayout layout) {
        if (search == null) {
            search = new EditBox(mc.font, 0, 0, 1, 18, Component.literal(Lang.get("搜索配方", "Search recipes")));
            search.setMaxLength(96);
            search.setResponder(value -> page = 0);
            search.setHint(Component.literal(Lang.get("搜索名称或配方 ID", "Search name or recipe ID")));
        }
        search.setX(layout.search().x());
        search.setY(layout.search().y());
        search.setWidth(layout.search().width());
    }

    private List<KnappingAccess.Target> filtered() {
        String query = search == null ? "" : search.getValue().strip().toLowerCase(Locale.ROOT);
        return helper.view().targets().stream().filter(target -> query.isEmpty()
                || target.id().toLowerCase(Locale.ROOT).contains(query)
                || target.result().getHoverName().getString().toLowerCase(Locale.ROOT).contains(query)).toList();
    }

    private int pages(List<?> entries, KnappingLayout layout) { return Math.max(1, (entries.size() + layout.rows() - 1) / layout.rows()); }

    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        buttons.clear();
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 400);
        try {
            if (open) {
                drawPicker(graphics, mouseX, mouseY, partialTick);
                return;
            }
            drawGrid(graphics);
            var view = helper.view();
            var button = KnappingLayout.helper(view.left(), view.top());
            button(graphics, button, helper.running() ? Lang.get("停止", "Stop") : Lang.get("削制助手", "Helper"), true, mouseX, mouseY, partialTick);
            if (helper.selected() != null) {
                text(graphics, helper.batchRequested() > 0 ? helper.batchCompleted() + " / " + helper.batchRequested() + Lang.get(" 次", " crafts")
                        : Lang.get("目标", "Target"), view.left() + 112, view.top() + 9, 58, MUTED);
                text(graphics, helper.selected().result().getHoverName().getString(), view.left() + 112, view.top() + 21, 58, TEXT);
                var preview = helper.preview();
                text(graphics, preview.reachable() ? Lang.get("剩余 " + preview.remaining(), "Left: " + preview.remaining()) : Lang.get("无法继续", "Cannot finish"),
                        view.left() + 112, view.top() + 33, 58, preview.reachable() ? ACCENT : 0xFFA0212A);
            }
            if (button.contains(mouseX, mouseY)) graphics.renderTooltip(mc.font, Component.literal(helper.status()), mouseX, mouseY);
        } finally { graphics.pose().popPose(); }
    }

    private void drawGrid(GuiGraphics graphics) {
        KnappingPlanner.Preview preview = helper.preview();
        if (preview == null) return;
        var view = helper.view();
        for (int cell = 0; cell < 25; cell++) {
            int x = view.left() + 12 + (cell % 5) * 16, y = view.top() + 12 + (cell / 5) * 16;
            int bit = 1 << cell;
            boolean keep = (preview.target() & bit) != 0, missing = (preview.missing() & bit) != 0;
            if (missing) {
                graphics.fill(x + 1, y + 1, x + 15, y + 15, 0x99B02C38);
                graphics.drawString(mc.font, "!", x + 6, y + 4, 0xFFFFFFFF, false);
            } else if (keep) {
                graphics.fill(x + 1, y + 1, x + 15, y + 3, 0xCC32A85A);
                graphics.drawString(mc.font, "+", x + 5, y + 4, 0xFFE0FFE7, false);
            } else if ((view.mask() & bit) != 0) {
                graphics.fill(x + 1, y + 1, x + 15, y + 15, 0x77D5833D);
                graphics.drawString(mc.font, "x", x + 5, y + 4, 0xFFFFE6C2, false);
            }
        }
    }

    private void drawPicker(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        KnappingLayout layout = layout();
        var panel = layout.panel();
        graphics.fill(0, 0, mc.screen.width, mc.screen.height, 0xA8000000);
        // Vanilla container bevel, not the Basalt theme or custom GL canvas.
        graphics.fill(panel.x(), panel.y(), panel.x() + panel.width(), panel.y() + panel.height(), 0xFF373737);
        graphics.fill(panel.x() + 1, panel.y() + 1, panel.x() + panel.width() - 1, panel.y() + panel.height() - 1, 0xFFFFFFFF);
        graphics.fill(panel.x() + 2, panel.y() + 2, panel.x() + panel.width() - 1, panel.y() + panel.height() - 1, 0xFF555555);
        graphics.fill(panel.x() + 2, panel.y() + 2, panel.x() + panel.width() - 2, panel.y() + panel.height() - 2, 0xFFC6C6C6);
        text(graphics, Lang.get("削制助手 · 指定次数制作", "Knapping helper · finite crafts"), panel.x() + 8, panel.y() + 8, panel.width() - 16, TEXT);
        if (layout.compact()) {
            text(graphics, Lang.get("请调小 GUI 缩放", "Reduce the GUI scale"), panel.x() + 4, panel.y() + 26, panel.width() - 8, MUTED);
            text(graphics, Lang.get("Esc 返回", "Esc to return"), panel.x() + 4, panel.y() + 40, panel.width() - 8, MUTED);
            return;
        }
        ensureSearch(layout);
        search.render(graphics, mouseX, mouseY, partialTick);
        List<KnappingAccess.Target> entries = filtered();
        int count = pages(entries, layout);
        page = Math.max(0, Math.min(page, count - 1));
        KnappingAccess.Target hovered = null;
        for (int row = 0; row < layout.rows(); row++) {
            int index = page * layout.rows() + row;
            if (index >= entries.size()) break;
            var rect = layout.row(row);
            var target = entries.get(index);
            String prefix = helper.selected() == target ? "> " : "";
            String name = prefix + target.result().getHoverName().getString() + " x" + target.result().getCount();
            button(graphics, rect, mc.font.plainSubstrByWidth(name, Math.max(0, rect.width() - 48)), true, mouseX, mouseY, partialTick);
            graphics.renderItem(target.result(), rect.x() + 3, rect.y() + 2);
            if (rect.contains(mouseX, mouseY)) hovered = target;
        }
        if (entries.isEmpty()) text(graphics, Lang.get("没有匹配当前材料的配方", "No matching recipes for this material"), panel.x() + 10, layout.rowsTop() + 5, panel.width() - 20, MUTED);
        button(graphics, layout.previous(), "<", page > 0, mouseX, mouseY, partialTick);
        button(graphics, layout.next(), ">", page + 1 < count, mouseX, mouseY, partialTick);
        String pageText = (page + 1) + " / " + count + "  ·  " + entries.size();
        graphics.drawString(mc.font, pageText, panel.x() + (panel.width() - mc.font.width(pageText)) / 2, layout.previous().y() + 5, MUTED, false);
        int details = layout.previous().y() + 24;
        String target = helper.selected() == null ? Lang.get("选择目标仅预览，不会扣料", "Selecting a target consumes nothing") : Lang.get("目标：", "Target: ") + helper.selected().result().getHoverName().getString();
        text(graphics, target, panel.x() + 8, details, panel.width() - 16, TEXT);
        if (!layout.shortDetails()) {
            text(graphics, helper.consumption(), panel.x() + 8, details + 12, panel.width() - 16, MUTED);
            text(graphics, helper.status(), panel.x() + 8, details + 24, panel.width() - 16, ACCENT);
        }
        button(graphics, layout.less(), "−", helper.craftCount() > 1 && !helper.running(), mouseX, mouseY, partialTick);
        button(graphics, layout.more(), "+", helper.craftCount() < 64 && !helper.running(), mouseX, mouseY, partialTick);
        String times = Integer.toString(helper.craftCount());
        graphics.drawString(mc.font, times, panel.x() + 51 - mc.font.width(times) / 2, layout.less().y() + 5, TEXT, false);
        int perCraft = helper.selected() == null ? 0 : helper.selected().result().getCount();
        String total = perCraft > 0 ? Lang.get(perCraft + " × " + helper.craftCount() + " = " + perCraft * helper.craftCount() + " 件", perCraft + " × " + helper.craftCount() + " = " + perCraft * helper.craftCount() + " items")
                : Lang.get("制作次数 1–64", "Crafts: 1–64");
        text(graphics, total, panel.x() + 101, layout.less().y() + 5, panel.width() - 109, MUTED);
        button(graphics, layout.start(), helper.craftCount() == 1 ? Lang.get("制作一次（手动收取）", "Make once (collect manually)")
                : Lang.get("批量 " + helper.craftCount() + " 次（自动收取）", "Batch " + helper.craftCount() + " (auto-collect)"), helper.canStart(), mouseX, mouseY, partialTick);
        button(graphics, layout.close(), Lang.get("返回预览", "Preview"), true, mouseX, mouseY, partialTick);
        if (hovered != null) {
            graphics.renderTooltip(mc.font, Component.literal(hovered.result().getHoverName().getString() + " · " + hovered.id()), mouseX, mouseY);
        } else if (mouseY >= details && panel.contains(mouseX, mouseY)) {
            graphics.renderTooltip(mc.font, Component.literal(helper.status() + " · " + helper.consumption()
                    + Lang.get(" · 次数大于 1 将自动收取并重新用料；手动操作即停止", " · More than one craft auto-collects and reuses material; manual input stops")), mouseX, mouseY);
        }
    }

    public boolean mouseClicked(double x, double y, int button) {
        var view = helper.view();
        if (button == 0) for (var entry : buttons.entrySet()) {
            if (entry.getKey().contains(x, y)) { entry.getValue().mouseClicked(x, y, button); break; }
        }
        if (!open) {
            if (button != 0 || !KnappingLayout.helper(view.left(), view.top()).contains(x, y)) return false;
            open = true;
            page = 0;
            if (!layout().compact()) ensureSearch(layout());
            return true;
        }
        KnappingLayout layout = layout();
        if (layout.compact() || button != 0) return true;
        ensureSearch(layout);
        if (layout.close().contains(x, y)) { close(); return true; }
        if (layout.start().contains(x, y)) { helper.startSelected(); return true; }
        if (layout.less().contains(x, y)) { helper.craftCount(helper.craftCount() - 1); return true; }
        if (layout.more().contains(x, y)) { helper.craftCount(helper.craftCount() + 1); return true; }
        if (layout.search().contains(x, y)) {
            // This standalone widget is not a Screen child, so it needs explicit focus.
            search.setFocused(true);
            search.mouseClicked(x, y, button);
            return true;
        }
        search.setFocused(false);
        List<KnappingAccess.Target> entries = filtered();
        page = Math.max(0, Math.min(page, pages(entries, layout) - 1));
        if (layout.previous().contains(x, y)) page = Math.max(0, page - 1);
        if (layout.next().contains(x, y)) page = Math.min(pages(entries, layout) - 1, page + 1);
        for (int row = 0; row < layout.rows(); row++) {
            int index = page * layout.rows() + row;
            if (index < entries.size() && layout.row(row).contains(x, y)) helper.select(entries.get(index));
        }
        return true;
    }

    public boolean keyPressed(int key, int scan, int modifiers) {
        if (!open) return false;
        if (key == GLFW.GLFW_KEY_ESCAPE) { close(); return true; }
        if (!layout().compact()) { ensureSearch(layout()); search.keyPressed(key, scan, modifiers); }
        return true;
    }

    public boolean charTyped(char character, int modifiers) {
        if (!open) return false;
        if (!layout().compact()) { ensureSearch(layout()); search.charTyped(character, modifiers); }
        return true;
    }

    private void text(GuiGraphics graphics, String text, int x, int y, int width, int color) {
        if (width > 0) graphics.drawString(mc.font, mc.font.plainSubstrByWidth(text, width), x, y, color, false);
    }

    private void button(GuiGraphics graphics, KnappingLayout.Rect rect, String label, boolean enabled, int mouseX, int mouseY, float partialTick) {
        Button widget = Button.builder(Component.literal(mc.font.plainSubstrByWidth(label, Math.max(0, rect.width() - 8))), ignored -> { })
                .bounds(rect.x(), rect.y(), rect.width(), rect.height()).build();
        widget.active = enabled;
        buttons.put(rect, widget);
        widget.render(graphics, mouseX, mouseY, partialTick);
    }
}
