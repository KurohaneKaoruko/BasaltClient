package mc.basalt.client.gui;

import mc.basalt.client.utils.GuiUtil;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import com.mojang.blaze3d.platform.InputConstants;

import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class BasaltClickGUI extends Screen {
    public static final BasaltClickGUI INSTANCE = new BasaltClickGUI();

    private static final Identifier LOGO = Identifier.fromNamespaceAndPath(BasaltClient.MOD_ID, "logo.png");
    private static final int LOGO_TEXTURE_WIDTH = 900;
    private static final int LOGO_TEXTURE_HEIGHT = 381;
    /** logo 纹理过滤只需设置一次（双线性 + mipmap，消除缩小采样锯齿）。 */

    private static final int HEADER_BG = new Color(20, 20, 20, 230).getRGB();
    private static final int MODULE_BG_DISABLED = new Color(30, 30, 30, 180).getRGB();
    private static final int MODULE_BG_ENABLED_START = new Color(40, 40, 40, 230).getRGB();
    private static final int MODULE_BG_ENABLED_END = new Color(20, 20, 20, 230).getRGB();
    private static final int ACCENT_COLOR = new Color(220, 220, 220, 255).getRGB();
    private static final int HOVER_OVERLAY = new Color(255, 255, 255, 20).getRGB();
    private static final int BORDER_COLOR = new Color(60, 60, 60, 255).getRGB();

    private static final int PANEL_X = 16;
    private static final int PANEL_Y = 30;
    private static final int CATEGORY_WIDTH = 132;
    private static final int CATEGORY_GAP = 8;
    private static final int CATEGORY_ROW_GAP = 10;
    private static final int HEADER_HEIGHT = 22;
    private static final int MODULE_HEIGHT = 18;
    private static final int MODULE_GAP = 1;

    private final Map<Category, Boolean> categoryExpanded = new EnumMap<>(Category.class);
    /** 搜索输入框（带光标/占位提示的原生输入体验）。 */
    private EditBox searchBox;

    public BasaltClickGUI() {
        super(Component.literal("ClickGUI"));
        for (Category category : Category.values()) {
            categoryExpanded.put(category, true);
        }
    }

    @Override
    protected void init() {
        searchBox = new EditBox(this.font, PANEL_X, 8, Math.min(230, this.width - PANEL_X * 2), 18,
                Component.literal("搜索"));
        searchBox.setMaxLength(32);
        searchBox.setHint(Component.literal(Lang.get("搜索模块...", "Search modules...")));
        this.addRenderableWidget(searchBox);
    }

    private String searchQuery() {
        return searchBox != null ? searchBox.getValue() : "";
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        // 自绘暗色遮罩。不调用 renderBackground：
        // 1.21.2+ 的模糊后处理为帧末延迟合成，会把本帧已绘制的面板等内容一并覆盖
        context.fill(0, 0, this.width, this.height, 0xC00E0E12);

        // 顶栏按钮悬停状态
        int searchWidthNow = Math.min(230, this.width - PANEL_X * 2);
        int themeX = PANEL_X + searchWidthNow + 6;
        int presetX = themeX + BUTTON_WIDTH + 4;
        int settingsX = presetX + BUTTON_WIDTH + 4;
        gearHover = mouseX >= themeX && mouseX <= themeX + BUTTON_WIDTH && mouseY >= 8 && mouseY <= 26;
        presetHover = mouseX >= presetX && mouseX <= presetX + BUTTON_WIDTH && mouseY >= 8 && mouseY <= 26;
        settingsHover = mouseX >= settingsX && mouseX <= settingsX + BUTTON_WIDTH && mouseY >= 8 && mouseY <= 26;

        // 顶栏功能按钮（搜索输入框由 super.render 绘制）
        drawTopButton(context, themeX, 8, Lang.get("主题", "Theme"), gearHover);
        drawTopButton(context, presetX, 8, Lang.get("预设", "Presets"), presetHover);
        drawTopButton(context, settingsX, 8, Lang.get("设置", "GUI"), settingsHover);

        String tooltipText = null;
        for (CategoryLayout layout : buildLayouts()) {
            Category category = layout.category();
            boolean expanded = categoryExpanded.getOrDefault(category, true);

            context.fill(layout.x(), layout.y(), layout.x() + CATEGORY_WIDTH, layout.y() + HEADER_HEIGHT, HEADER_BG);
            GuiUtil.border(context, layout.x(), layout.y(), CATEGORY_WIDTH, HEADER_HEIGHT, BORDER_COLOR);

            String headerLabel = (expanded ? "- " : "+ ") + category.name;
            Component headerText = Component.literal(headerLabel);
            int textWidth = font.width(headerText);
            context.text(font, headerText, layout.x() + (CATEGORY_WIDTH - textWidth) / 2, layout.y() + 7, ACCENT_COLOR);

            if (!expanded) {
                continue;
            }

            int moduleY = layout.y() + HEADER_HEIGHT + 1;
            for (Module module : layout.modules()) {
                boolean isHovered = mouseX >= layout.x() && mouseX <= layout.x() + CATEGORY_WIDTH && mouseY >= moduleY && mouseY <= moduleY + MODULE_HEIGHT;

                if (module.isEnabled()) {
                    context.fillGradient(layout.x(), moduleY, layout.x() + CATEGORY_WIDTH, moduleY + MODULE_HEIGHT, MODULE_BG_ENABLED_START, MODULE_BG_ENABLED_END);
                    context.fill(layout.x(), moduleY, layout.x() + 2, moduleY + MODULE_HEIGHT, ThemeManager.get().accent());
                } else {
                    context.fill(layout.x(), moduleY, layout.x() + CATEGORY_WIDTH, moduleY + MODULE_HEIGHT, MODULE_BG_DISABLED);
                }

                if (isHovered) {
                    context.fill(layout.x(), moduleY, layout.x() + CATEGORY_WIDTH, moduleY + MODULE_HEIGHT, HOVER_OVERLAY);
                    tooltipText = Lang.moduleDescription(module);
                }

                GuiUtil.border(context, layout.x(), moduleY, CATEGORY_WIDTH, MODULE_HEIGHT, BORDER_COLOR);

                Component moduleText = Component.literal(Lang.moduleDisplayName(module));
                int moduleTextColor = module.isEnabled() ? 0xFFFFFFFF : 0xFFAAAAAA;
                context.text(font, moduleText, layout.x() + 6, moduleY + 5, moduleTextColor);

                String bindName = module.getKeyName();
                Component bindText = Component.literal(bindName.equals("NONE") ? "-" : bindName);
                int bindWidth = font.width(bindText);
                context.text(font, bindText, layout.x() + CATEGORY_WIDTH - bindWidth - 4, moduleY + 5, 0xFF909090);

                moduleY += MODULE_HEIGHT + MODULE_GAP;
            }
        }

        if (tooltipText != null) {
            context.setTooltipForNextFrame(Component.literal(tooltipText), mouseX, mouseY);
        }

        // 搜索输入框等原版控件
        super.extractRenderState(context, mouseX, mouseY, delta);

        context.text(
                font,
                Component.literal(Lang.get("左键: 开关  右键: 设置  中键: 绑定  标题: 折叠", "LMB: Toggle  RMB: Settings  MMB: Bind  Header: Collapse")),
                10,
                this.height - 14,
                0xB0B0B0
        );

        drawLogo(context);
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubled) {
        // 顶栏功能按钮
        int searchWidth = Math.min(230, this.width - PANEL_X * 2);
        int themeX = PANEL_X + searchWidth + 6;
        int presetX = themeX + BUTTON_WIDTH + 4;
        int settingsX = presetX + BUTTON_WIDTH + 4;
        if (event.button() == 0 && event.y() >= 8 && event.y() <= 26) {
            if (event.x() >= themeX && event.x() <= themeX + BUTTON_WIDTH) {
                if (this.minecraft != null) {
                    this.minecraft.gui.setScreen(new ThemeScreen(this));
                }
                return true;
            }
            if (event.x() >= presetX && event.x() <= presetX + BUTTON_WIDTH) {
                if (this.minecraft != null) {
                    this.minecraft.gui.setScreen(new PresetScreen(this));
                }
                return true;
            }
            if (event.x() >= settingsX && event.x() <= settingsX + BUTTON_WIDTH) {
                if (this.minecraft != null) {
                    this.minecraft.gui.setScreen(new GuiSettingsScreen(this));
                }
                return true;
            }
        }

        for (CategoryLayout layout : buildLayouts()) {
            int headerX1 = layout.x();
            int headerY1 = layout.y();
            int headerX2 = layout.x() + CATEGORY_WIDTH;
            int headerY2 = layout.y() + HEADER_HEIGHT;

            if (event.x() >= headerX1 && event.x() <= headerX2 && event.y() >= headerY1 && event.y() <= headerY2 && event.button() == 0) {
                categoryExpanded.put(layout.category(), !categoryExpanded.getOrDefault(layout.category(), true));
                return true;
            }

            if (!categoryExpanded.getOrDefault(layout.category(), true)) {
                continue;
            }

            int moduleY = layout.y() + HEADER_HEIGHT + 1;
            for (Module module : layout.modules()) {
                if (event.x() >= layout.x() && event.x() <= layout.x() + CATEGORY_WIDTH && event.y() >= moduleY && event.y() <= moduleY + MODULE_HEIGHT) {
                    if (event.button() == 0) {
                        module.toggle();
                        return true;
                    }

                    if (event.button() == 1) {
                        if (minecraft != null) {
                            minecraft.gui.setScreen(new ModuleSettingsScreen(module, this));
                        }
                        return true;
                    }

                    if (event.button() == 2) {
                        // 中键：直接进入按键绑定模式
                        if (minecraft != null) {
                            minecraft.gui.setScreen(new ModuleSettingsScreen(module, this, true));
                        }
                        return true;
                    }
                }
                moduleY += MODULE_HEIGHT + MODULE_GAP;
            }
        }

        return super.mouseClicked(event, doubled);
    }

    /** 顶栏文字按钮。 */
    private void drawTopButton(GuiGraphicsExtractor context, int x, int y, String label, boolean hover) {
        context.fill(x, y, x + BUTTON_WIDTH, y + 18, hover ? MODULE_BG_ENABLED_START : HEADER_BG);
        GuiUtil.border(context, x, y, BUTTON_WIDTH, 18, hover ? ThemeManager.get().accent() : BORDER_COLOR);
        context.text(font, Component.literal(label), x + (BUTTON_WIDTH - font.width(label)) / 2, y + 5,
                hover ? 0xFFFFFFFF : 0xFFC8C8D0);
    }

    private static final int BUTTON_WIDTH = 44;
    private boolean gearHover;
    private boolean presetHover;
    private boolean settingsHover;

    private List<CategoryLayout> buildLayouts() {
        List<CategoryLayout> layouts = new ArrayList<>();

        int x = PANEL_X;
        int y = PANEL_Y;
        int rowHeight = 0;

        int maxX = this.width - PANEL_X;

        for (Category category : Category.values()) {
            List<Module> modules = getFilteredModules(category);
            boolean expanded = categoryExpanded.getOrDefault(category, true);
            int panelHeight = HEADER_HEIGHT + 1 + (expanded ? modules.size() * (MODULE_HEIGHT + MODULE_GAP) : 0);

            if (x + CATEGORY_WIDTH > maxX) {
                x = PANEL_X;
                y += rowHeight + CATEGORY_ROW_GAP;
                rowHeight = 0;
            }

            layouts.add(new CategoryLayout(category, x, y, modules));

            rowHeight = Math.max(rowHeight, panelHeight);
            x += CATEGORY_WIDTH + CATEGORY_GAP;
        }

        return layouts;
    }

    private List<Module> getFilteredModules(Category category) {
        List<Module> modules = Modules.get().getByCategory(category);
        String query = searchQuery();
        if (query.isBlank()) {
            return modules;
        }

        String needle = query.toLowerCase(Locale.ROOT);
        return modules.stream()
                .filter(module -> module.getName().toLowerCase(Locale.ROOT).contains(needle)
                        || Lang.moduleDisplayName(module).toLowerCase(Locale.ROOT).contains(needle)
                        || module.getDescription().toLowerCase(Locale.ROOT).contains(needle))
                .toList();
    }

    private void drawLogo(GuiGraphicsExtractor context) {
        int maxLogoSize = 150;
        int margin = 8;
        int logoWidth;
        int logoHeight;

        if (LOGO_TEXTURE_WIDTH >= LOGO_TEXTURE_HEIGHT) {
            logoWidth = maxLogoSize;
            logoHeight = Math.max(1, (int) Math.round((double) maxLogoSize * LOGO_TEXTURE_HEIGHT / LOGO_TEXTURE_WIDTH));
        } else {
            logoHeight = maxLogoSize;
            logoWidth = Math.max(1, (int) Math.round((double) maxLogoSize * LOGO_TEXTURE_WIDTH / LOGO_TEXTURE_HEIGHT));
        }

        // 26.3：blit 直接用 Identifier，混合与采样由 GUI 管线管理，无需手动 RenderSystem 状态
        context.blit(
                LOGO,
                this.width - logoWidth - margin,
                this.height - logoHeight - margin,
                logoWidth,
                logoHeight,
                0.0f,
                0.0f,
                LOGO_TEXTURE_WIDTH,
                LOGO_TEXTURE_HEIGHT
        );
    }

    /** 禁用原版背景（毛玻璃为帧末延迟合成，会覆盖 GUI 内容）。 */
    @Override
    public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private record CategoryLayout(Category category, int x, int y, List<Module> modules) {
    }
}
