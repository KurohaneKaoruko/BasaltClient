package mc.basalt.client.gui;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.system.config.ConfigManager;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.movement.Scaffold;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.ui.widget.ClickGuiLayout;
import mc.basalt.client.ui.widget.UiKit;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

/** Compact category panels over a dimmed game background. */
public class BasaltClickGUI extends Screen {
    public static final BasaltClickGUI INSTANCE = new BasaltClickGUI();
    private static final int PANE_MARGIN = 10;

    private EditBox searchBox;
    private int horizontalScroll;
    private boolean draggingScrollbar;
    private double scrollbarGrabOffset;
    private Module tooltipModule;
    private long tooltipSince;
    private final EnumMap<Category, Integer> verticalScroll = new EnumMap<>(Category.class);
    private final EnumSet<Category> collapsedCategories = EnumSet.noneOf(Category.class);

    public BasaltClickGUI() {
        super(Component.literal("Basalt"));
    }

    @Override
    protected void init() {
        String query = searchBox == null ? "" : searchBox.getValue();
        setFocused(null);
        clearWidgets();
        draggingScrollbar = false;
        tooltipModule = null;
        ClickGuiLayout.Frame frame = frame();
        searchBox = new EditBox(font, frame.searchX() + 9, frame.searchY() + 6,
                Math.max(1, frame.searchWidth() - 18), 14,
                Component.literal(Lang.get("搜索模块", "Search modules")));
        searchBox.setBordered(false);
        searchBox.setMaxLength(64);
        searchBox.setFormatter((value, position) -> UiKit.styled(value).getVisualOrderText());
        searchBox.setHint(UiKit.styled(Lang.get("搜索模块… Ctrl+F", "Search modules… Ctrl+F")));
        searchBox.setValue(query);
        searchBox.setResponder(value -> {
            horizontalScroll = 0;
            verticalScroll.clear();
        });
        addRenderableWidget(searchBox);
    }

    private ClickGuiLayout.Frame frame() {
        return ClickGuiLayout.frame(width, height);
    }

    private List<List<Module>> moduleGroups() {
        String query = searchBox == null ? "" : searchBox.getValue().strip().toLowerCase(Locale.ROOT);
        return Arrays.stream(Category.values()).map(category -> Modules.get().getByCategory(category).stream()
                .filter(module -> !ThemeManager.get().isOnlyEnabledModules() || module.isEnabled())
                .filter(module -> query.isEmpty() || (module.getName() + " " + module.getDisplayName() + " "
                        + module.getDescription() + " " + Lang.moduleDescription(module))
                        .toLowerCase(Locale.ROOT).contains(query))
                .toList()).toList();
    }

    private boolean isCollapsed(Category category) {
        return collapsedCategories.contains(category) && (searchBox == null || searchBox.getValue().isBlank());
    }

    private ClickGuiLayout.Panes panes(ClickGuiLayout.Frame frame, List<List<Module>> groups) {
        List<Integer> counts = groups.stream().map(List::size).toList();
        List<Boolean> collapsed = Arrays.stream(Category.values()).map(this::isCollapsed).toList();
        ClickGuiLayout.Panes layout = ClickGuiLayout.panes(frame, counts, collapsed, horizontalScroll);
        horizontalScroll = Mth.clamp(horizontalScroll, 0, layout.maxHorizontalScroll());
        return layout;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        ClickGuiLayout.Frame frame = frame();
        int backdropAlpha = Math.round(ThemeManager.get().getClickGuiBackdropAlpha() * 255);
        graphics.fill(0, 0, width, height, (backdropAlpha << 24));

        drawNavigation(graphics, mouseX, mouseY, frame);
        drawSearch(graphics, mouseX, mouseY, frame);

        List<List<Module>> groups = moduleGroups();
        ClickGuiLayout.Panes paneLayout = panes(frame, groups);
        Module hoveredModule = null;
        graphics.enableScissor(PANE_MARGIN, frame.contentTop(), frame.width() - PANE_MARGIN,
                frame.contentBottom());
        for (ClickGuiLayout.Pane pane : paneLayout.panes()) {
            Category category = Category.values()[pane.index()];
            List<Module> modules = groups.get(pane.index());
            Module hovered = drawPane(graphics, mouseX, mouseY, frame, pane, category, modules);
            if (hovered != null) {
                hoveredModule = hovered;
            }
        }
        graphics.disableScissor();
        drawHorizontalScrollbar(graphics, frame, paneLayout);

        if (hoveredModule != tooltipModule) {
            tooltipModule = hoveredModule;
            tooltipSince = System.nanoTime();
        }
        super.render(graphics, mouseX, mouseY, delta);
        if (ThemeManager.get().isModuleTooltipsEnabled() && hoveredModule != null
                && System.nanoTime() - tooltipSince >= 500_000_000L) {
            String tooltip = Lang.moduleDescription(hoveredModule);
            if (hoveredModule instanceof Scaffold scaffold && hoveredModule.isEnabled()) {
                tooltip += "\n" + scaffold.getStatus();
            }
            graphics.renderTooltip(font,
                    font.split(UiKit.styled(tooltip), Math.max(1, Math.min(260, frame.width() - 24))),
                    mouseX, mouseY);
        }
    }

    private void drawNavigation(GuiGraphics graphics, int mouseX, int mouseY,
                                ClickGuiLayout.Frame frame) {
        ClickGuiNavigation.render(graphics, mouseX, mouseY, width, height, 0);
    }

    private void drawSearch(GuiGraphics graphics, int mouseX, int mouseY,
                            ClickGuiLayout.Frame frame) {
        int y = frame.searchY();
        boolean focused = searchBox != null && searchBox.isFocused();
        boolean searchHover = contains(mouseX, mouseY, frame.searchX(), y,
                frame.searchWidth(), ClickGuiLayout.SEARCH_HEIGHT);
        int searchBorder = focused ? tint(accent(), 230) : searchHover ? tint(accent(), 150) : 0x663C3545;
        graphics.fill(frame.searchX(), y, frame.searchX() + frame.searchWidth(),
                y + ClickGuiLayout.SEARCH_HEIGHT, searchBorder);
        graphics.fill(frame.searchX() + 1, y + 1, frame.searchX() + frame.searchWidth() - 1,
                y + ClickGuiLayout.SEARCH_HEIGHT - 1, 0xEE050507);

        boolean filterHover = contains(mouseX, mouseY, frame.filterX(), y,
                frame.filterWidth(), ClickGuiLayout.SEARCH_HEIGHT);
        boolean onlyEnabled = ThemeManager.get().isOnlyEnabledModules();
        graphics.fill(frame.filterX(), y, frame.filterX() + frame.filterWidth(),
                y + ClickGuiLayout.SEARCH_HEIGHT,
                onlyEnabled ? tint(accent(), 180) : filterHover ? 0xD20A090D : 0xB608080A);
        String filterLabel = Lang.get("已启用", "Enabled");
        UiKit.drawCenteredText(graphics,
                UiKit.fitText(filterLabel, Math.max(1, frame.filterWidth() - 6)),
                frame.filterX() + frame.filterWidth() / 2, y + 7,
                onlyEnabled ? 0xFFF5EFFA : 0xFFB8B2C0);
    }

    private Module drawPane(GuiGraphics graphics, int mouseX, int mouseY, ClickGuiLayout.Frame frame,
                            ClickGuiLayout.Pane pane, Category category, List<Module> modules) {
        int x = pane.x();
        int y = pane.y();
        int right = x + pane.width();
        boolean collapsed = isCollapsed(category);
        boolean panelHover = contains(mouseX, mouseY, x, y, pane.width(), pane.height());
        int panelAlpha = Math.round(ThemeManager.get().getClickGuiPanelAlpha() * 255);
        graphics.fill(x, y, right, y + pane.height(), (panelAlpha << 24));
        if (panelHover) {
            graphics.fill(right - 1, y, right, y + pane.height(), 0x80443A50);
        }

        graphics.fill(x, y, right, y + ClickGuiLayout.PANE_HEADER_HEIGHT, 0xDD050507);
        graphics.fill(x, y + ClickGuiLayout.PANE_HEADER_HEIGHT - 1,
                right, y + ClickGuiLayout.PANE_HEADER_HEIGHT, accent());
        String label = Lang.isEn() ? category.name() : category.name;
        String count = String.valueOf(modules.size());
        String marker = collapsed ? "+" : "−";
        int labelX = x + 9;
        int countWidth = ThemeManager.get().isCategoryCountsEnabled() ? UiKit.textWidth(count) + 8 : 0;
        int labelMaxWidth = Math.max(1, right - labelX - countWidth - UiKit.textWidth(marker) - 16);
        UiKit.drawText(graphics, UiKit.fitText(label, labelMaxWidth), labelX, y + 6, 0xFFF0EBF4);
        if (ThemeManager.get().isCategoryCountsEnabled()) {
            UiKit.drawText(graphics, count,
                    right - UiKit.textWidth(marker) - UiKit.textWidth(count) - 9, y + 7, 0xFFA49BAA);
        }
        UiKit.drawText(graphics, marker,
                right - UiKit.textWidth(marker) - 6, y + 7,
                panelHover ? accent() : 0xFFB7ADBF);

        if (collapsed) {
            return null;
        }

        if (modules.isEmpty()) {
            UiKit.drawText(graphics, Lang.get("没有匹配项", "No matching modules"),
                    x + 11, y + ClickGuiLayout.PANE_HEADER_HEIGHT + 6, 0xFF8F8996);
            return null;
        }

        int scroll = verticalScroll.getOrDefault(category, 0);
        int maxScroll = ClickGuiLayout.maxVerticalScroll(pane.height(), modules.size());
        scroll = Mth.clamp(scroll, 0, maxScroll);
        verticalScroll.put(category, scroll);
        Module hoveredModule = null;
        int rowsTop = y + ClickGuiLayout.PANE_HEADER_HEIGHT;
        graphics.enableScissor(x, rowsTop, right, y + pane.height());
        for (ClickGuiLayout.Row row : ClickGuiLayout.rows(pane, modules.size(), scroll)) {
            Module module = modules.get(row.index());
            int rowY = row.y();
            boolean hover = contains(mouseX, mouseY, row.x(), rowY, row.width(), row.height())
                    && frame.containsContent(mouseX, mouseY)
                    && contains(mouseX, mouseY, x, rowsTop, pane.width(),
                    pane.height() - ClickGuiLayout.PANE_HEADER_HEIGHT);
            if (hover) {
                graphics.fill(row.x(), rowY, row.x() + row.width(), rowY + row.height(), 0x242A3444);
                hoveredModule = module;
            }
            int textColor = module.isEnabled() ? accent() : hover ? 0xFFE5DDEB : 0xFFB7AFBD;
            if (module.isEnabled()) {
                graphics.fill(row.x() + 3, rowY + 5, row.x() + 5, rowY + row.height() - 5, accent());
            }
            String name = UiKit.fitText(Lang.moduleDisplayName(module),
                    Math.max(1, row.width() - 32));
            UiKit.drawText(graphics, name, row.x() + 11,
                    rowY + (row.height() - UiKit.UI_LINE_HEIGHT) / 2, textColor);
            UiKit.drawText(graphics, "›", row.x() + row.width() - 10, rowY + 6,
                    hover ? accent() : 0xFF766D7B);
        }
        graphics.disableScissor();
        drawPaneScrollbar(graphics, pane, modules.size(), scroll);
        return hoveredModule;
    }

    private void drawPaneScrollbar(GuiGraphics graphics, ClickGuiLayout.Pane pane,
                                   int itemCount, int scroll) {
        int maxScroll = ClickGuiLayout.maxVerticalScroll(pane.height(), itemCount);
        if (maxScroll <= 0) {
            return;
        }
        int top = pane.y() + ClickGuiLayout.PANE_HEADER_HEIGHT + 1;
        int bottom = pane.y() + pane.height() - 2;
        int viewport = Math.max(1, bottom - top);
        int content = ClickGuiLayout.PANE_HEADER_HEIGHT + itemCount * ClickGuiLayout.ROW_HEIGHT;
        int thumbHeight = Math.max(12, viewport * viewport / Math.max(viewport, content));
        int travel = Math.max(0, viewport - thumbHeight);
        int thumbY = top + (int) ((long) travel * scroll / maxScroll);
        graphics.fill(pane.x() + pane.width() - 2, top, pane.x() + pane.width() - 1,
                bottom, 0x724F4955);
        graphics.fill(pane.x() + pane.width() - 2, thumbY,
                pane.x() + pane.width() - 1, thumbY + thumbHeight, tint(accent(), 210));
    }

    private void drawHorizontalScrollbar(GuiGraphics graphics, ClickGuiLayout.Frame frame,
                                         ClickGuiLayout.Panes paneLayout) {
        if (paneLayout.maxHorizontalScroll() <= 0) {
            return;
        }
        ClickGuiLayout.Scrollbar scrollbar = ClickGuiLayout.horizontalScrollbar(frame, paneLayout,
                horizontalScroll);
        graphics.fill(scrollbar.x(), scrollbar.y() + 2,
                scrollbar.x() + scrollbar.width(), scrollbar.y() + 3, 0x80514A56);
        graphics.fill(scrollbar.thumbX(), scrollbar.y(), scrollbar.thumbX() + scrollbar.thumbWidth(),
                scrollbar.y() + 5, tint(accent(), 230));
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        ClickGuiLayout.Frame frame = frame();
        List<List<Module>> groups = moduleGroups();
        ClickGuiLayout.Panes paneLayout = panes(frame, groups);
        ClickGuiLayout.Scrollbar scrollbar = ClickGuiLayout.horizontalScrollbar(frame, paneLayout,
                horizontalScroll);
        if (button == 0 && scrollbar.contains(x, y)) {
            boolean onThumb = x >= scrollbar.thumbX() && x < scrollbar.thumbX() + scrollbar.thumbWidth();
            horizontalScroll = onThumb ? horizontalScroll : scrollbar.scrollAt(x);
            draggingScrollbar = true;
            scrollbarGrabOffset = onThumb ? x - scrollbar.thumbX() : scrollbar.thumbWidth() / 2.0;
            return true;
        }
        if (button == 0) {
            int page = ClickGuiNavigation.pageAt(x, y, width, height);
            if (page >= 0) {
                ClickGuiNavigation.open(minecraft, this, page);
                return true;
            }
        }

        int searchY = frame.searchY();
        if (button == 0 && contains(x, y, frame.searchX(), searchY,
                frame.searchWidth(), ClickGuiLayout.SEARCH_HEIGHT)) {
            setFocused(searchBox);
            searchBox.setFocused(true);
            searchBox.mouseClicked(x, searchBox.getY() + 4, button);
            return true;
        }
        if (button == 0 && contains(x, y, frame.filterX(), searchY,
                frame.filterWidth(), ClickGuiLayout.SEARCH_HEIGHT)) {
            ThemeManager.get().setOnlyEnabledModules(!ThemeManager.get().isOnlyEnabledModules());
            verticalScroll.clear();
            ConfigManager.save();
            return true;
        }

        if (!frame.containsContent(x, y)) {
            return super.mouseClicked(x, y, button);
        }
        for (ClickGuiLayout.Pane pane : paneLayout.panes()) {
            Category category = Category.values()[pane.index()];
            if (!pane.contains(x, y)) {
                continue;
            }
            if (button == 0 && y < pane.y() + ClickGuiLayout.PANE_HEADER_HEIGHT) {
                if (isCollapsed(category)) {
                    collapsedCategories.remove(category);
                } else {
                    collapsedCategories.add(category);
                }
                return true;
            }
            if (isCollapsed(category)) {
                return true;
            }

            List<Module> modules = groups.get(pane.index());
            int scroll = Mth.clamp(verticalScroll.getOrDefault(category, 0), 0,
                    ClickGuiLayout.maxVerticalScroll(pane.height(), modules.size()));
            int rowIndex = ClickGuiLayout.rowAt(frame, pane, modules.size(), scroll, x, y);
            if (rowIndex >= 0) {
                Module module = modules.get(rowIndex);
                boolean settingsClick = x >= pane.x() + pane.width() - 19;
                if ((button == 1 || button == 2 || (button == 0 && settingsClick)) && minecraft != null) {
                    minecraft.setScreen(new ModuleSettingsScreen(module, this, button == 2));
                } else if (button == 0) {
                    module.toggle();
                }
                return true;
            }
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        ClickGuiLayout.Frame frame = frame();
        List<List<Module>> groups = moduleGroups();
        ClickGuiLayout.Panes paneLayout = panes(frame, groups);
        if (!frame.containsContent(x, y) && !hasShiftDown()) {
            return super.mouseScrolled(x, y, horizontal, vertical);
        }
        if (hasShiftDown()) {
            horizontalScroll = Mth.clamp(horizontalScroll - (int) (vertical * 48),
                    0, paneLayout.maxHorizontalScroll());
            return paneLayout.maxHorizontalScroll() > 0;
        }
        for (ClickGuiLayout.Pane pane : paneLayout.panes()) {
            if (!pane.contains(x, y)) {
                continue;
            }
            Category category = Category.values()[pane.index()];
            if (isCollapsed(category)) {
                return true;
            }
            int max = ClickGuiLayout.maxVerticalScroll(pane.height(), groups.get(pane.index()).size());
            int offset = Mth.clamp(verticalScroll.getOrDefault(category, 0)
                    - (int) (vertical * ClickGuiLayout.ROW_HEIGHT * 3), 0, max);
            verticalScroll.put(category, offset);
            return true;
        }
        return frame.containsContent(x, y) ? true : super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key >= 0 && BasaltClient.CLICK_GUI_KEY != null
                && BasaltClient.CLICK_GUI_KEY.matches(key, scanCode)) {
            onClose();
            return true;
        }
        if (key == GLFW.GLFW_KEY_F && hasControlDown()) {
            setFocused(searchBox);
            searchBox.setFocused(true);
            return true;
        }
        if (searchBox != null && key == GLFW.GLFW_KEY_ESCAPE
                && searchBox.isFocused() && !searchBox.getValue().isEmpty()) {
            searchBox.setValue("");
            return true;
        }
        if (key == GLFW.GLFW_KEY_PAGE_UP || key == GLFW.GLFW_KEY_PAGE_DOWN) {
            int direction = key == GLFW.GLFW_KEY_PAGE_DOWN ? 1 : -1;
            ClickGuiLayout.Frame frame = frame();
            List<List<Module>> groups = moduleGroups();
            ClickGuiLayout.Panes paneLayout = panes(frame, groups);
            for (Category category : Category.values()) {
                if (isCollapsed(category)) {
                    continue;
                }
                int paneHeight = paneLayout.panes().get(category.ordinal()).height();
                int max = ClickGuiLayout.maxVerticalScroll(paneHeight,
                        groups.get(category.ordinal()).size());
                int offset = Mth.clamp(verticalScroll.getOrDefault(category, 0)
                        + direction * Math.max(1, paneHeight - ClickGuiLayout.PANE_HEADER_HEIGHT), 0, max);
                verticalScroll.put(category, offset);
            }
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (draggingScrollbar && button == 0) {
            ClickGuiLayout.Frame frame = frame();
            ClickGuiLayout.Panes paneLayout = panes(frame, moduleGroups());
            ClickGuiLayout.Scrollbar scrollbar = ClickGuiLayout.horizontalScrollbar(frame, paneLayout,
                    horizontalScroll);
            horizontalScroll = scrollbar.scrollAt(mouseX - scrollbarGrabOffset
                    + scrollbar.thumbWidth() / 2.0);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (draggingScrollbar && button == 0) {
            draggingScrollbar = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private static boolean contains(double x, double y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }

    private static int accent() {
        return ThemeManager.get().accent();
    }

    private static int tint(int color, int alpha) {
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        ConfigManager.save();
        super.removed();
    }
}
