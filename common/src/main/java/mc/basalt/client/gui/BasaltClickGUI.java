package mc.basalt.client.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import mc.basalt.client.BasaltClient;
import mc.basalt.client.system.config.ConfigManager;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.movement.Scaffold;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.ui.widget.ClickGuiLayout;
import mc.basalt.client.utils.GuiUtil;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class BasaltClickGUI extends Screen {
    public static final BasaltClickGUI INSTANCE = new BasaltClickGUI();
    private static final int MARGIN = 12;
    private static final int BODY_TOP = 64;
    private static final int BUTTON_WIDTH = 40;
    private static final int BUTTON_GAP = 4;
    private static final ResourceLocation LOGO = ResourceLocation.fromNamespaceAndPath(BasaltClient.MOD_ID, "logo.png");
    private final Map<Category, Boolean> expanded = new EnumMap<>(Category.class);
    private EditBox searchBox;
    private boolean onlyEnabled;
    private int scrollOffset;
    private int contentHeight;
    private boolean logoFilterApplied;

    public BasaltClickGUI() {
        super(Component.literal("Basalt"));
    }

    @Override
    protected void init() {
        String query = searchBox == null ? "" : searchBox.getValue();
        setFocused(null);
        clearWidgets();
        searchBox = new EditBox(font, MARGIN, 35, searchWidth(), 20, Component.literal(Lang.get("搜索模块", "Search modules")));
        searchBox.setMaxLength(64);
        searchBox.setHint(Component.literal(Lang.get("搜索模块… Ctrl+F", "Search… Ctrl+F")));
        searchBox.setValue(query);
        searchBox.setResponder(value -> scrollOffset = 0);
        addRenderableWidget(searchBox);
    }

    private int searchWidth() {
        return Math.max(48, Math.min(360, width - MARGIN * 2 - 4 * (BUTTON_WIDTH + BUTTON_GAP)));
    }

    private int toolbarX(int index) {
        return MARGIN + searchWidth() + BUTTON_GAP + index * (BUTTON_WIDTH + BUTTON_GAP);
    }

    private int bodyBottom() {
        return height - 26;
    }

    private int maxScroll() {
        return Math.max(0, contentHeight - (bodyBottom() - BODY_TOP));
    }

    private List<CategoryPanel> panels() {
        List<List<Module>> groups = new ArrayList<>();
        List<Integer> sizes = new ArrayList<>();
        for (Category category : Category.values()) {
            List<Module> filtered = filtered(category);
            groups.add(filtered);
            sizes.add(expanded.getOrDefault(category, true) ? filtered.size() : -1);
        }
        ClickGuiLayout.Layout layout = ClickGuiLayout.compute(width - MARGIN * 2 - 6, sizes);
        contentHeight = layout.height();
        scrollOffset = Mth.clamp(scrollOffset, 0, maxScroll());
        List<CategoryPanel> panels = new ArrayList<>();
        for (ClickGuiLayout.Panel panel : layout.panels()) {
            panels.add(new CategoryPanel(Category.values()[panel.index()], groups.get(panel.index()),
                    panel.x() + MARGIN, panel.y() + BODY_TOP - scrollOffset, panel.width(), panel.height()));
        }
        return panels;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, 0xEC0C0F16);
        graphics.fill(0, 0, width, 60, 0xFF131823);
        graphics.drawString(font, "BASALT  /  " + BasaltClient.displayVersion(), MARGIN, 12, 0xFFE9EDF5);
        if (width >= 500) {
            long enabled = Modules.get().getAll().stream().filter(Module::isEnabled).count();
            graphics.drawString(font, enabled + Lang.get(" 个模块已开启", " modules enabled"), 170, 12, 0xFF8F9BAF);
        }
        drawLogo(graphics);
        String[] labels = {Lang.get("主题", "Theme"), Lang.get("预设", "Preset"), Lang.get("设置", "GUI"), Lang.get("已开", "On")};
        for (int i = 0; i < labels.length; i++) {
            int x = toolbarX(i);
            boolean hover = contains(mouseX, mouseY, x, 35, BUTTON_WIDTH, 20);
            graphics.fill(x, 35, x + BUTTON_WIDTH, 55, i == 3 && onlyEnabled ? 0xFF34435A : hover ? 0xFF303B4E : 0xFF222A38);
            GuiUtil.border(graphics, x, 35, BUTTON_WIDTH, 20, hover || i == 3 && onlyEnabled ? accent() : 0xFF3A4454);
            graphics.drawCenteredString(font, labels[i], x + BUTTON_WIDTH / 2, 41, 0xFFDDE4F0);
        }

        List<CategoryPanel> panels = panels();
        Module hoveredModule = null;
        boolean inBody = mouseY >= BODY_TOP && mouseY < bodyBottom();
        graphics.enableScissor(0, BODY_TOP, width, bodyBottom());
        for (CategoryPanel panel : panels) {
            graphics.fill(panel.x, panel.y, panel.x + panel.width, panel.y + panel.height, 0xFF191F2B);
            GuiUtil.border(graphics, panel.x, panel.y, panel.width, panel.height, 0xFF30394A);
            graphics.fill(panel.x, panel.y, panel.x + panel.width, panel.y + ClickGuiLayout.HEADER, 0xFF232C3A);
            String name = Lang.isEn() ? panel.category.name() : panel.category.name;
            String marker = expanded.getOrDefault(panel.category, true) ? "− " : "+ ";
            graphics.drawString(font, marker + name, panel.x + 8, panel.y + 9, 0xFFE4E9F2);
            String count = String.valueOf(panel.modules.size());
            graphics.drawString(font, count, panel.x + panel.width - font.width(count) - 8, panel.y + 9, 0xFF8F9DB2);
            if (!expanded.getOrDefault(panel.category, true)) {
                continue;
            }
            if (panel.modules.isEmpty()) {
                graphics.drawString(font, Lang.get("无匹配模块", "No matches"), panel.x + 8, panel.y + ClickGuiLayout.HEADER + 7, 0xFF66758D);
            }
            int y = panel.y + ClickGuiLayout.HEADER + 2;
            for (Module module : panel.modules) {
                boolean hover = inBody && contains(mouseX, mouseY, panel.x, y, panel.width, ClickGuiLayout.ROW);
                if (module.isEnabled() || hover) {
                    graphics.fill(panel.x + 1, y, panel.x + panel.width - 1, y + ClickGuiLayout.ROW,
                            hover ? 0xFF303B4D : 0xFF242D3C);
                }
                if (module.isEnabled()) {
                    graphics.fill(panel.x + 1, y + 4, panel.x + 3, y + ClickGuiLayout.ROW - 4, accent());
                }
                String bind = module.getKey() == -1 ? "" : module.getKeyName();
                bind = font.plainSubstrByWidth(bind, Math.max(1, panel.width / 3));
                int bindWidth = bind.isEmpty() ? 0 : font.width(bind) + 8;
                String label = font.plainSubstrByWidth(Lang.moduleDisplayName(module), Math.max(1, panel.width - bindWidth - 20));
                graphics.drawString(font, label, panel.x + 9, y + 7, module.isEnabled() ? 0xFFF1F4FA : 0xFFAAB6CA);
                graphics.drawString(font, bind, panel.x + panel.width - font.width(bind) - 8, y + 7, 0xFF7A8AA2);
                if (hover) {
                    hoveredModule = module;
                }
                y += ClickGuiLayout.ROW;
            }
        }
        graphics.disableScissor();
        if (maxScroll() > 0) {
            int viewport = bodyBottom() - BODY_TOP;
            int thumb = Math.max(18, viewport * viewport / contentHeight);
            int y = BODY_TOP + (viewport - thumb) * scrollOffset / maxScroll();
            graphics.fill(width - 6, BODY_TOP, width - 3, bodyBottom(), 0xFF253045);
            graphics.fill(width - 6, y, width - 3, y + thumb, accent());
        }
        graphics.fill(0, bodyBottom(), width, height, 0xFF131823);
        String hint = Lang.get("左键开关 · 右键设置 · 中键绑定 · 滚轮浏览", "LMB toggle · RMB settings · MMB bind · Scroll to browse");
        graphics.drawString(font, font.plainSubstrByWidth(hint, width - MARGIN * 2), MARGIN, height - 16, 0xFF8D9CB3);
        super.render(graphics, mouseX, mouseY, delta);
        if (hoveredModule != null) {
            String tooltip = Lang.moduleDescription(hoveredModule);
            if (hoveredModule instanceof Scaffold scaffold && hoveredModule.isEnabled()) {
                tooltip += "\n" + scaffold.getStatus();
            }
            graphics.renderTooltip(font, font.split(Component.literal(tooltip), Math.min(260, width - 24)), mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button == 0 && y >= 35 && y < 55) {
            for (int index = 0; index < 4; index++) {
                if (!contains(x, y, toolbarX(index), 35, BUTTON_WIDTH, 20)) {
                    continue;
                }
                if (index == 3) {
                    onlyEnabled = !onlyEnabled;
                    scrollOffset = 0;
                } else if (minecraft != null) {
                    minecraft.setScreen(switch (index) {
                        case 0 -> new ThemeScreen(this);
                        case 1 -> new PresetScreen(this);
                        default -> new GuiSettingsScreen(this);
                    });
                }
                return true;
            }
        }
        if (y < BODY_TOP || y >= bodyBottom()) {
            return super.mouseClicked(x, y, button);
        }
        for (CategoryPanel panel : panels()) {
            if (button == 0 && contains(x, y, panel.x, panel.y, panel.width, ClickGuiLayout.HEADER)) {
                expanded.put(panel.category, !expanded.getOrDefault(panel.category, true));
                return true;
            }
            if (!expanded.getOrDefault(panel.category, true)) {
                continue;
            }
            int rowY = panel.y + ClickGuiLayout.HEADER + 2;
            for (Module module : panel.modules) {
                if (contains(x, y, panel.x, rowY, panel.width, ClickGuiLayout.ROW)) {
                    if (button == 0) {
                        module.toggle();
                    } else if ((button == 1 || button == 2) && minecraft != null) {
                        minecraft.setScreen(new ModuleSettingsScreen(module, this, button == 2));
                    }
                    return true;
                }
                rowY += ClickGuiLayout.ROW;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (y >= BODY_TOP && y < bodyBottom()) {
            scrollOffset -= (int) (vertical * ClickGuiLayout.ROW * 2);
            scrollOffset = Mth.clamp(scrollOffset, 0, maxScroll());
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key >= 0 && BasaltClient.CLICK_GUI_KEY != null && BasaltClient.CLICK_GUI_KEY.matches(key, scanCode)) {
            onClose();
            return true;
        }
        if (key == GLFW.GLFW_KEY_F && hasControlDown()) {
            setFocused(searchBox);
            searchBox.setFocused(true);
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && searchBox.isFocused() && !searchBox.getValue().isEmpty()) {
            searchBox.setValue("");
            return true;
        }
        if (key == GLFW.GLFW_KEY_PAGE_UP || key == GLFW.GLFW_KEY_PAGE_DOWN) {
            scrollOffset += (key == GLFW.GLFW_KEY_PAGE_DOWN ? 1 : -1) * (bodyBottom() - BODY_TOP);
            scrollOffset = Mth.clamp(scrollOffset, 0, maxScroll());
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    private List<Module> filtered(Category category) {
        String query = searchBox == null ? "" : searchBox.getValue().strip().toLowerCase(Locale.ROOT);
        return Modules.get().getByCategory(category).stream()
                .filter(module -> !onlyEnabled || module.isEnabled())
                .filter(module -> query.isEmpty() || (module.getName() + " " + module.getDisplayName() + " "
                        + module.getDescription() + " " + Lang.moduleDescription(module)).toLowerCase(Locale.ROOT).contains(query))
                .toList();
    }

    private static boolean contains(double x, double y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }

    private static int accent() { return ThemeManager.get().accent(); }

    private void drawLogo(GuiGraphics graphics) {
        if (minecraft == null || width < 360) {
            return;
        }
        if (!logoFilterApplied) {
            AbstractTexture texture = minecraft.getTextureManager().getTexture(LOGO);
            texture.setFilter(true, false);
            logoFilterApplied = true;
        }
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        graphics.blit(LOGO, width - 94, 4, 78, 26, 0.0F, 0.0F, 900, 381, 900, 381);
        RenderSystem.disableBlend();
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) { }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void removed() { ConfigManager.save(); super.removed(); }

    private record CategoryPanel(Category category, List<Module> modules, int x, int y, int width, int height) { }
}
