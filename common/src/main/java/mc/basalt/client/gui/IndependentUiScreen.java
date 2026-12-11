package mc.basalt.client.gui;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.event.events.MouseEvent;
import mc.basalt.client.system.config.ConfigManager;
import mc.basalt.client.system.config.MacroManager;
import mc.basalt.client.system.config.PresetManager;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.tweaks.TweakGroup;
import mc.basalt.client.system.modules.tweaks.TweakModule;
import mc.basalt.client.system.settings.*;
import mc.basalt.client.ui.hud.HudElement;
import mc.basalt.client.ui.hud.HudManager;
import mc.basalt.client.ui.hud.elements.InfoElement;
import mc.basalt.client.ui.renderer.*;
import mc.basalt.client.ui.theme.Lang;
import mc.basalt.client.ui.theme.ThemeManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.IntConsumer;

/** All Basalt pages use the same standalone GL canvas; Screen supplies only lifecycle and input. */
public class IndependentUiScreen extends Screen {
    public enum Page { MODULES, MODULE_SETTINGS, HUD, THEME, PRESETS, INTERFACE, HUD_EDITOR, COMMAND_BLOCK, CUSTOM }
    private static final int WINDOW = 0xFC14151B, PANEL = 0xFF1B1C24, BORDER = 0xFF2A2B36;
    private static final int TEXT = 0xFFF0F0F5, MUTED = 0xFF9699AB, QUIET = 0xFF686C80;
    private static final float BODY = 13, SMALL = 11;
    protected static UiCanvas canvas;
    protected static UiFont typeface;
    private final Screen parent;
    private Page page;
    private Category category = Category.Combat;
    private Module selected;
    private final UiTextInput search = new UiTextInput(100);
    private final Map<String, Float> animations = new HashMap<>();
    private final List<Hit> hits = new ArrayList<>();
    private final List<Field> fields = new ArrayList<>();
    private final Map<String, Float> scrolls = new HashMap<>();
    private UiViewport viewport;
    private UiPanelLayout layout;
    private UiCategoryLayout overview;
    private final java.util.Set<Category> collapsed = java.util.EnumSet.noneOf(Category.class);
    private final Map<Category, UiPanelLayout.Box> categoryBoxes = new java.util.EnumMap<>(Category.class);
    private float overviewScroll;
    private final java.util.Set<String> expandedOptions = new java.util.HashSet<>();
    private Hit dragging;
    private Focus focus;
    private Module bindingModule;
    private KeybindSetting bindingSetting;
    private String tooltip, status = "";
    private String hoverKey = "";
    private long hoverSince, lastFrame, opened;
    private float pointerX, pointerY, elapsed;
    private boolean enabledOnly;
    private String presetName = "", deletePreset;
    private List<String> presets = List.of();
    private boolean presetsDirty = true;
    private HudElement hudDragging;
    private float hudOffsetX, hudOffsetY;
    private net.minecraft.world.level.block.entity.CommandBlockEntity commandBlock;
    private String commandName = "";
    private boolean commandUpdates = true;

    private record Hit(String id, UiPanelLayout.Box box, IntConsumer click, Consumer<Float> drag) { }
    private record Field(String id, UiPanelLayout.Box box, String value, int limit, Consumer<String> change, boolean secret) { }
    private static final class Focus {
        final String id;
        final UiTextInput input;
        final Consumer<String> change;
        final boolean secret;
        float offset;
        Focus(Field field) { id = field.id; input = new UiTextInput(field.limit); input.set(field.value); change = field.change; secret = field.secret; }
    }

    public IndependentUiScreen(Page page, Screen parent) {
        super(Component.literal("Basalt"));
        this.page = page;
        this.parent = parent;
        enabledOnly = ThemeManager.get().isOnlyEnabledModules();
    }

    public static IndependentUiScreen commandBlockExtras(net.minecraft.world.level.block.entity.CommandBlockEntity block, Screen parent) {
        IndependentUiScreen screen = new IndependentUiScreen(Page.COMMAND_BLOCK, parent);
        screen.commandBlock = block;
        screen.commandName = block.getCommandBlock().getName().getString();
        var data = block.getCommandBlock().save(new net.minecraft.nbt.CompoundTag(), Minecraft.getInstance().level.registryAccess());
        screen.commandUpdates = data.getBoolean("UpdateLastExecution");
        return screen;
    }

    protected final void selectModule(Module module, boolean bind) {
        selected = module;
        if (module != null) category = module.getCategory();
        if (bind) bindingModule = module;
    }

    @Override
    protected void init() {
        clearWidgets();
        lastFrame = opened = System.nanoTime();
        if (page == Page.HUD_EDITOR) HudEditorScreen.setIndependentActive(true);
    }

    private static void resources() {
        canvas = UiResources.canvas();
        typeface = UiResources.font();
    }

    public static void closeRenderer() {
        UiResources.close();
        canvas = null; typeface = null;
    }

    public static int atlasCount() { return typeface == null ? 0 : typeface.atlasCount(); }
    public static int shaderProgram() { return canvas == null ? 0 : canvas.shaderProgram(); }
    public Page page() { return page; }
    public final boolean isCapturingBinding() { return bindingModule != null || bindingSetting != null; }
    public final boolean isEditingText() { return focus != null; }

    private UiViewport viewport() {
        var window = minecraft.getWindow();
        return UiViewport.forInterface(window.getWidth(), window.getHeight(), window.getScreenWidth(), ThemeManager.get().getInterfaceScale());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        graphics.flush();
        viewport = viewport();
        pointerX = viewport.pointerX(mouseX, width);
        pointerY = viewport.pointerY(mouseY, height);
        long now = System.nanoTime();
        elapsed = Math.max(0.001f, Math.min(0.1f, (now - lastFrame) / 1_000_000_000f));
        lastFrame = now;
        hits.clear(); fields.clear(); tooltip = null;
        resources();
        canvas.begin(viewport);
        try {
            if (minecraft.level == null) canvas.rect(0, 0, viewport.width(), viewport.height(), 0, 0xFF0C0E14);
            if (page == Page.CUSTOM) { renderCustom(graphics); return; }
            if (page == Page.HUD_EDITOR) { renderHudEditor(); return; }
            if (page == Page.MODULES) {
                moduleOverview(); tooltip(now);
                if (bindingModule != null || bindingSetting != null) bindingOverlay();
                return;
            }
            layout = UiPanelLayout.centered(viewport.width(), viewport.height());
            float reveal = Math.min(1, (now - opened) / 150_000_000f);
            int dim = Math.round(ThemeManager.get().getClickGuiBackdropAlpha() * 255);
            canvas.rect(0, 0, viewport.width(), viewport.height(), 0, dim << 24);
            canvas.shadow(layout.x(), layout.y() + 8, layout.width(), layout.height(), 14, 15, (int) (80 * reveal) << 24);
            canvas.rect(layout.x(), layout.y(), layout.width(), layout.height(), 12,
                    alpha(WINDOW, Math.round(ThemeManager.get().getClickGuiPanelAlpha() * 255)));
            canvas.border(layout.x(), layout.y(), layout.width(), layout.height(), 12, 1, BORDER);
            sidebar();
            header();
            switch (page) {
                case MODULE_SETTINGS -> details();
                case HUD -> hud();
                case THEME -> theme();
                case PRESETS -> presets();
                case INTERFACE -> preferences();
                case COMMAND_BLOCK -> commandBlock();
                default -> { }
            }
            footer();
            tooltip(now);
            if (bindingModule != null || bindingSetting != null) bindingOverlay();
        } finally { canvas.end(); }
    }

    private int accent() { return ThemeManager.get().accent(); }
    private static String tr(String zh, String en) { return Lang.get(zh, en); }
    private static int alpha(int color, int alpha) { return alpha << 24 | color & 0xFFFFFF; }
    protected final void text(String text, float x, float y, float size, int color) { typeface.draw(canvas, text, x, y, size, color); }
    private void text(String text, float x, float y, int color) { text(text, x, y, BODY, color); }
    protected final void fit(String text, float x, float y, float max, float size, int color) { text(typeface.fit(text, size, max), x, y, size, color); }
    private boolean contains(float x, float y, float w, float h) { return new UiPanelLayout.Box(x, y, w, h).contains(pointerX, pointerY); }
    private float animation(String key, boolean enabled) {
        float value = UiViewport.approach(animations.getOrDefault(key, enabled ? 1f : 0f), enabled ? 1 : 0, elapsed);
        animations.put(key, value);
        return value;
    }

    protected final void hit(String id, float x, float y, float w, float h, IntConsumer click) {
        hit(id, new UiPanelLayout.Box(x, y, w, h), click, null);
    }

    private void hit(String id, UiPanelLayout.Box box, IntConsumer click, Consumer<Float> drag) {
        UiPanelLayout.Box visible = canvas.visibleBox(box);
        if (!visible.isEmpty()) hits.add(new Hit(id, visible, click, drag));
    }

    private void sidebar() {
        float x = layout.x(), y = layout.y(), w = layout.sidebarWidth();
        canvas.rect(x + 1, y + 1, w - 1, layout.height() - 2, 11, 0xFF111218);
        canvas.rect(x + w, y + 1, 1, layout.height() - 2, 0, BORDER);
        canvas.rect(x + 22, y + 25, 7, 18, 3, accent());
        text("BASALT", x + 39, y + 22, 18, TEXT);
        text("CLIENT  /  " + BasaltClient.displayVersion(), x + 22, y + 51, 9, QUIET);
        float cursor = y + 100;
        String[] info = switch (page) {
            case MODULE_SETTINGS -> new String[]{tr("模块参数", "MODULE SETTINGS"), tr("右键进入，ESC 返回", "ESC to return to modules")};
            case HUD -> new String[]{tr("屏幕信息", "ON SCREEN"), tr("显示与布局", "Visibility & layout")};
            case THEME -> new String[]{tr("外观", "APPEARANCE"), tr("颜色与细节", "Color & details")};
            case PRESETS -> new String[]{tr("配置", "CONFIGURATION"), tr("保存当前习惯", "Your preferences")};
            default -> new String[]{tr("界面", "INTERFACE"), tr("尺寸与操作习惯", "Size & preferences")};
        };
        text(info[0], x + 22, cursor - 20, SMALL, QUIET);
        fit(info[1], x + 22, cursor + 2, w - 35, BODY, MUTED);
        float bottom = y + layout.height() - 95;
        canvas.rect(x + 20, bottom, w - 40, 1, 0, BORDER);
        text(tr("随时调整，自动保存", "Changes saved"), x + 22, bottom + 16, SMALL, MUTED);
        text(tr("右 Shift 打开", "Right Shift to open"), x + 22, bottom + 36, 9, QUIET);
        text(tr("ESC 返回", "ESC to go back"), x + 22, bottom + 55, 9, QUIET);
    }

    private String pageName(Page page) {
        return switch (page) {
            case MODULES, MODULE_SETTINGS -> tr("模块", "Modules"); case HUD -> "HUD"; case THEME -> tr("主题", "Theme");
            case PRESETS -> tr("预设", "Presets"); case INTERFACE -> tr("界面", "Interface"); default -> "HUD";
        };
    }

    private void header() {
        float x = layout.contentX(), y = layout.y();
        float tabX = x;
        for (Page tab : new Page[]{Page.MODULES, Page.HUD, Page.THEME, Page.PRESETS, Page.INTERFACE}) {
            String label = pageName(tab);
            float w = typeface.width(label, BODY) + 26;
            boolean active = page == tab || tab == Page.MODULES && page == Page.MODULE_SETTINGS;
            text(label, tabX + 11, y + 23, active ? TEXT : MUTED);
            if (active) canvas.rect(tabX + 10, y + 55, w - 20, 2, 1, accent());
            else if (contains(tabX, y + 16, w, 40)) canvas.rect(tabX + 10, y + 55, w - 20, 2, 1, BORDER);
            hit("page:" + tab, tabX, y + 14, w, 45, button -> { if (button == 0) navigate(tab); });
            tabX += w + 4;
        }
        button("close", "×", layout.x() + layout.width() - 41, y + 19, 24, 24, false, this::onClose);
        canvas.rect(x, y + 63, layout.contentWidth(), 1, 0, BORDER);
    }

    private void navigate(Page next) {
        commit(); page = next; focus = null; dragging = null; deletePreset = null; presetsDirty = true;
        status = ""; bindingModule = null; bindingSetting = null;
    }

    private List<Module> filtered() {
        String query = search.text().strip().toLowerCase(Locale.ROOT);
        return Modules.get().getAll().stream()
                .filter(module -> matches(module, query) || module instanceof TweakGroup group
                        && group.options().stream().anyMatch(option -> matches(option, query)))
                .filter(module -> !enabledOnly || module.isEnabled()).toList();
    }

    private boolean matches(Module module, String query) {
        return query.isEmpty() || (module.getName() + " " + module.getDisplayName() + " " + module.getDescription()
                + " " + Lang.moduleDescription(module)).toLowerCase(Locale.ROOT).contains(query);
    }

    private void moduleOverview() {
        overview = UiCategoryLayout.of(viewport.width(), viewport.height(), Category.values().length, overviewScroll);
        overviewScroll = overview.scroll();
        layout = new UiPanelLayout(overview.x(), overview.y(), overview.width(), overview.height() + 68);
        categoryBoxes.clear();
        float x = overview.x(), y = overview.y(), width = overview.width();
        canvas.rect(0, 0, viewport.width(), viewport.height(), 0, Math.round(ThemeManager.get().getClickGuiBackdropAlpha() * 255) << 24);
        canvas.rect(x, y, width, 53, 8, 0xF514151B);
        canvas.rect(x + 15, y + 17, 3, 18, 1, accent());
        text("BASALT", x + 27, y + 12, 18, TEXT);
        float nav = x + 133;
        for (Page destination : new Page[]{Page.HUD, Page.THEME, Page.PRESETS, Page.INTERFACE}) {
            String name = pageName(destination);
            float size = typeface.width(name, BODY) + 22;
            button("page:" + destination, name, nav, y + 12, size, 29, false, () -> navigate(destination));
            nav += size + 6;
        }
        float searchWidth = Math.max(130, Math.min(260, width - (nav - x) - 123));
        field("search", search.text(), tr("搜索全部功能…", "Search all modules…"), x + width - searchWidth - 104, y + 11, searchWidth, 31, 100, search::set);
        button("enabled-filter", tr("已开", "ON"), x + width - 94, y + 11, 47, 31, enabledOnly, () -> {
            enabledOnly = !enabledOnly; ThemeManager.get().setOnlyEnabledModules(enabledOnly); commit();
        });
        button("close", "×", x + width - 36, y + 14, 24, 24, false, this::onClose);
        List<Module> filtered = filtered();
        canvas.clip(x, overview.panelTop(), width, overview.height());
        for (Category current : Category.values()) {
            List<Module> entries = filtered.stream().filter(module -> module.getCategory() == current).toList();
            float px = overview.panelX(current.ordinal()), py = overview.panelTop(), pw = overview.panelWidth();
            boolean closed = collapsed.contains(current) && search.text().isBlank();
            float ph = overview.panelHeight(entries.size(), closed);
            canvas.shadow(px, py + 4, pw, ph, 8, 8, 0x40000000);
            canvas.rect(px, py, pw, ph, 7, alpha(WINDOW, Math.round(ThemeManager.get().getClickGuiPanelAlpha() * 255)));
            canvas.border(px, py, pw, ph, 7, 1, BORDER);
            text(Lang.isEn() ? current.name() : current.name, px + 13, py + 8, BODY, TEXT);
            if (ThemeManager.get().isCategoryCountsEnabled()) {
                String count = Integer.toString(entries.size());
                text(count, px + pw - 36 - typeface.width(count, SMALL), py + 10, SMALL, QUIET);
            }
            text(closed ? "+" : "−", px + pw - 24, py + 8, BODY, MUTED);
            hit("cat:" + current, px, py, pw, 35, button -> {
                if (button == 0) { category = current; if (!collapsed.add(current)) collapsed.remove(current); }
            });
            if (closed) continue;
            float listTop = py + 37, height = Math.max(0, ph - 42);
            UiPanelLayout.Box column = canvas.visibleBox(new UiPanelLayout.Box(px, listTop, pw, height));
            categoryBoxes.put(current, column);
            if (column.contains(pointerX, pointerY)) category = current;
            String scrollId = "category:" + current;
            float scroll = clampScroll(scrollId, entries.size() * 26, height);
            canvas.clip(px + 1, listTop, pw - 2, height);
            for (int i = 0; i < entries.size(); i++) {
                Module module = entries.get(i);
                float row = listTop + i * 26 - scroll;
                if (row + 26 < listTop || row > listTop + height) continue;
                boolean hover = column.contains(pointerX, pointerY) && contains(px + 3, row, pw - 6, 26);
                float active = animation("overview:" + module.getName(), module.isEnabled());
                if (active > 0.01f || hover) canvas.rect(px + 3, row, pw - 6, 25, 4, alpha(hover ? 0xFF43414F : accent(), Math.round(hover ? 54 : active * 30)));
                if (module.isEnabled()) canvas.rect(px + 3, row + 6, 2, 13, 1, accent());
                String key = module.getKey() == -1 ? "" : module.getKeyName();
                key = typeface.fit(key, SMALL, Math.min(76, pw * 0.3f));
                float keyWidth = key.isEmpty() ? 0 : typeface.width(key, SMALL) + 12;
                fit(Lang.moduleDisplayName(module), px + 13, row + 3, Math.max(1, pw - 26 - keyWidth), BODY,
                        module.isEnabled() ? TEXT : MUTED);
                if (!key.isEmpty()) {
                    float keyX = px + pw - 13 - keyWidth;
                    canvas.rect(keyX, row + 4, keyWidth, 19, 4, 0xFF252632);
                    text(key, keyX + 6, row + 5, SMALL, 0xFFCCC3E5);
                }
                if (hover) tooltip = Lang.moduleDisplayName(module) + (module.getKey() == -1 ? "" : " [" + module.getKeyName() + "]")
                        + "\n" + Lang.moduleDescription(module);
                hit("module:" + module.getName(), px + 3, row, pw - 6, 26, button -> {
                    if (button == 0) { module.toggle(); commit(); }
                    else if (button == 1) minecraft.setScreen(new ModuleSettingsScreen(module, this));
                    else if (button == 2) { focus = null; bindingModule = module; }
                });
            }
            canvas.unclip();
            scrollbar(px + pw - 3, listTop, height, entries.size() * 26, scroll);
        }
        canvas.unclip();
        float bottom = Math.min(viewport.height() - 22, overview.panelTop() + overview.height() + 11);
        fit(tr("左键 开关  ·  右键 参数  ·  中键 绑定  ·  滚轮 浏览分类  ·  Shift+滚轮 横向", "Left click Toggle  ·  Right click Settings  ·  Middle click Bind  ·  Scroll a column  ·  Shift+Scroll across"),
                x, bottom, width - 90, 10, MUTED);
    }

    private void details() {
        if (selected == null) return;
        float x = layout.contentX(), y = layout.top(), w = layout.contentWidth();
        fit(Lang.moduleDisplayName(selected), x + 6, y - 1, w - 64, 19, TEXT);
        toggle("selected-enabled", x + w - 43, y + 7, selected::isEnabled, value -> selected.setEnabled(value), y, layout.bottom());
        String categoryName = Lang.isEn() ? selected.getCategory().name() : selected.getCategory().name;
        text(categoryName + "  /  " + selected.getName(), x + 7, y + 29, SMALL, QUIET);
        List<String> desc = typeface.wrap(Lang.moduleDescription(selected), SMALL, w - 14);
        float descY = y + 52;
        for (String line : desc.stream().limit(3).toList()) { text(line, x + 7, descY, SMALL, MUTED); descY += 17; }
        float buttonY = descY + 12;
        button("module-bind", tr("绑定  ", "Bind  ") + selected.getKeyName(), x + 5, buttonY, Math.min(184, w * 0.57f), 28,
                false, () -> { focus = null; bindingModule = selected; });
        button("module-reset", tr("重置参数", "Reset"), x + w - 91, buttonY, 86, 28, false, () -> {
            if (selected instanceof TweakGroup group) group.resetOptions();
            else selected.getSettings().forEach(Setting::reset);
            focus = null; commit(); status = tr("参数已恢复默认", "Settings reset");
        });
        float top = buttonY + 46, height = layout.bottom() - top;
        if (selected instanceof TweakGroup group) {
            groupDetails(group, x, top, w, height);
            return;
        }
        List<Setting<?>> settings = selected.getSettings().stream().filter(Setting::isVisible).toList();
        float total = settings.stream().mapToInt(setting -> setting instanceof StringSetting ? 75 : 51).sum();
        float scroll = clampScroll("settings", total, height);
        canvas.clip(x, top, w, Math.max(0, height));
        float cursor = top - scroll;
        for (Setting<?> setting : settings) {
            int stride = setting instanceof StringSetting ? 75 : 51;
            if (cursor + stride >= top && cursor < top + height) setting(setting, x + 7, cursor, w - 18, top, top + height);
            cursor += stride;
        }
        canvas.unclip();
        scrollbar(x + w - 1, top, height, total, scroll);
        if (settings.isEmpty()) text(tr("无需额外设置", "No additional settings"), x + 8, top + 16, SMALL, QUIET);
    }

    private float optionHeight(TweakModule option) {
        if (!expandedOptions.contains(option.getName())) return 55;
        return 95 + option.getSettings().stream().filter(Setting::isVisible)
                .mapToInt(setting -> setting instanceof StringSetting ? 75 : 51).sum();
    }

    private void groupDetails(TweakGroup group, float x, float top, float w, float height) {
        float total = (float) group.options().stream().mapToDouble(this::optionHeight).sum();
        float scroll = clampScroll("settings", total, height);
        canvas.clip(x, top, w, Math.max(0, height));
        float cursor = top - scroll;
        for (TweakModule option : group.options()) {
            float optionHeight = optionHeight(option);
            if (cursor + optionHeight < top || cursor > top + height) { cursor += optionHeight; continue; }
            float y = cursor;
            boolean expanded = expandedOptions.contains(option.getName());
            canvas.rect(x + 2, y, w - 4, 50, 5, option.isEnabled() ? alpha(accent(), 18) : PANEL);
            text(expanded ? "−" : "+", x + 12, y + 8, BODY, MUTED);
            fit(Lang.moduleDisplayName(option), x + 32, y + 5, w - 105, BODY, TEXT);
            String note = group.isEnabled() ? (option.isEnabled() ? tr("已选择", "Selected") : tr("未选择", "Not selected"))
                    : tr("总开关已关闭，保留此项选择", "Master off; selection is retained");
            if (option.getKey() != -1) note = option.getKeyName() + "  ·  " + note;
            fit(note, x + 32, y + 28, w - 105, 10, QUIET);
            clippedHit("option-expand:" + option.getName(), x + 3, y, w - 61, 50, top, top + height, button -> {
                if (button == 2) { focus = null; bindingModule = option; }
                else if (button == 0 || button == 1) {
                    focus = null;
                    if (!expandedOptions.add(option.getName())) expandedOptions.remove(option.getName());
                }
            });
            toggle("option-enabled:" + option.getName(), x + w - 46, y + 16, option::isEnabled, option::setEnabled, top, top + height);
            if (canvas.visibleBox(new UiPanelLayout.Box(x, y, w, 50)).contains(pointerX, pointerY)) tooltip = Lang.moduleDescription(option);
            if (expanded) {
                if (y + 58 >= top && y + 86 <= top + height) {
                    button("option-bind:" + option.getName(), tr("绑定  ", "Bind  ") + option.getKeyName(), x + 15, y + 58, 175, 28, false,
                            () -> { focus = null; bindingModule = option; });
                }
                float settingY = y + 95;
                for (Setting<?> setting : option.getSettings().stream().filter(Setting::isVisible).toList()) {
                    int stride = setting instanceof StringSetting ? 75 : 51;
                    if (settingY + stride >= top && settingY < top + height) setting(option, setting, x + 18, settingY, w - 37, top, top + height);
                    settingY += stride;
                }
            }
            cursor += optionHeight;
        }
        canvas.unclip();
        scrollbar(x + w - 1, top, height, total, scroll);
    }

    private void setting(Setting<?> setting, float x, float y, float w, float clipTop, float clipBottom) {
        setting(selected, setting, x, y, w, clipTop, clipBottom);
    }

    private void setting(Module owner, Setting<?> setting, float x, float y, float w, float clipTop, float clipBottom) {
        String id = owner.getName() + ":" + setting.getName();
        String name = Lang.settingName(setting);
        if (setting instanceof BooleanSetting bool) {
            fit(name, x, y + 7, w - 50, BODY, TEXT);
            toggle(id, x + w - 34, y + 11, bool::get, bool::set, clipTop, clipBottom);
        } else if (setting instanceof DoubleSetting number) {
            slider(id, name, x, y, w, number.getMin(), number.getMax(), number.getIncrement(), number::get, number::set, clipTop, clipBottom);
        } else if (setting instanceof ModeSetting mode) {
            fit(name, x, y + 4, w * 0.55f, BODY, TEXT);
            float bx = x + w * 0.58f;
            canvas.rect(bx, y + 3, w * 0.42f, 28, 5, PANEL);
            fit(mode.get(), bx + 9, y + 8, w * 0.42f - 25, SMALL, 0xFFCEC2F9);
            text("›", x + w - 13, y + 7, MUTED);
            clippedHit(id, bx, y + 3, w * 0.42f, 28, clipTop, clipBottom, button -> { if (button == 0) { mode.cycle(); commit(); } });
        } else if (setting instanceof KeybindSetting key) {
            fit(name, x, y + 5, w * 0.57f, BODY, TEXT);
            float bx = x + w * 0.6f;
            canvas.rect(bx, y + 3, w * 0.4f, 28, 5, PANEL);
            fit(key.getKeyName(), bx + 9, y + 9, w * 0.4f - 15, SMALL, MUTED);
            clippedHit(id, bx, y + 3, w * 0.4f, 28, clipTop, clipBottom, button -> { if (button == 0) { focus = null; bindingSetting = key; } });
        } else if (setting instanceof StringSetting value) {
            fit(name, x, y + 1, w, SMALL, MUTED);
            if (y + 28 >= clipTop && y + 57 <= clipBottom) field(id, value.get(), name, x, y + 25, w, 31, StringSetting.MAX_LENGTH, value::set);
            else { canvas.rect(x, y + 25, w, 31, 5, PANEL); fit(value.get(), x + 9, y + 31, w - 18, SMALL, MUTED); }
        }
        canvas.rect(x, y + (setting instanceof StringSetting ? 67 : 44), w, 1, 0, 0x60323341);
    }

    private void clippedHit(String id, float x, float y, float w, float h, float top, float bottom, IntConsumer click) {
        float sy = Math.max(y, top), ey = Math.min(y + h, bottom);
        if (ey > sy) hit(id, x, sy, w, ey - sy, click);
    }

    private void toggle(String id, float x, float y, BooleanSupplier get, Consumer<Boolean> set, float top, float bottom) {
        float a = animation(id, get.getAsBoolean());
        canvas.rect(x, y, 32, 17, 8.5f, mix(0xFF393C4A, accent(), a));
        canvas.rect(x + 3 + a * 15, y + 3, 11, 11, 5.5f, 0xFFF1F0F8);
        clippedHit(id, x - 4, y - 6, 40, 29, top, bottom, button -> { if (button == 0) { set.accept(!get.getAsBoolean()); commit(); } });
    }

    private static int mix(int from, int to, float amount) {
        int result = 0xFF000000;
        for (int shift : new int[]{0, 8, 16}) result |= Math.round((from >> shift & 255) * (1 - amount) + (to >> shift & 255) * amount) << shift;
        return result;
    }

    private void slider(String id, String label, float x, float y, float w, double min, double max, double step,
                        DoubleSupplier get, DoubleConsumer set, float top, float bottom) {
        double value = get.getAsDouble();
        fit(label, x, y, w - 70, BODY, TEXT);
        String number = number(value);
        text(number, x + w - typeface.width(number, SMALL), y + 2, SMALL, MUTED);
        float sy = y + 29;
        float fraction = (float) Math.max(0, Math.min(1, (value - min) / Math.max(0.00001, max - min)));
        canvas.rect(x, sy, w, 3, 1.5f, 0xFF353745);
        canvas.rect(x, sy, w * fraction, 3, 1.5f, accent());
        canvas.rect(x + fraction * w - 4, sy - 2.5f, 8, 8, 4, TEXT);
        Consumer<Float> drag = px -> {
            double next = min + Math.max(0, Math.min(1, (px - x) / w)) * (max - min);
            if (step > 0) next = Math.round(next / step) * step;
            set.accept(Math.max(min, Math.min(max, next)));
        };
        float hy = Math.max(y + 20, top), hb = Math.min(y + 40, bottom);
            if (hb > hy) hit(id, new UiPanelLayout.Box(x - 5, hy, w + 10, hb - hy), button -> { if (button == 0) drag.accept(pointerX); }, drag);
    }

    private static String number(double value) {
        return java.math.BigDecimal.valueOf(value).setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    protected final void button(String id, String label, float x, float y, float w, float h, boolean primary, Runnable action) {
        boolean hover = contains(x, y, w, h);
        canvas.rect(x, y, w, h, 5, primary ? accent() : hover ? 0xFF303240 : PANEL);
        if (!primary) canvas.border(x, y, w, h, 5, 1, hover ? 0xFF474553 : BORDER);
        float size = h <= 28 ? SMALL : BODY;
        String fitted = typeface.fit(label, size, w - 12);
        text(fitted, x + (w - typeface.width(fitted, size)) / 2, y + (h - size * 1.45f) / 2, size, primary || hover ? TEXT : MUTED);
        hit(id, x, y, w, h, button -> { if (button == 0) action.run(); });
    }

    private void field(String id, String value, String placeholder, float x, float y, float w, float h, int max, Consumer<String> change) {
        textField(id, value, placeholder, x, y, w, h, max, false, change);
    }

    protected final void textField(String id, String value, String placeholder, float x, float y, float w, float h, int max, boolean secret, Consumer<String> change) {
        Field field = new Field(id, canvas.visibleBox(new UiPanelLayout.Box(x, y, w, h)), value, max, change, secret);
        if (!field.box.isEmpty()) fields.add(field);
        boolean active = focus != null && focus.id.equals(id);
        canvas.rect(x, y, w, h, 6, 0xFF101117);
        canvas.border(x, y, w, h, 6, 1, active ? alpha(accent(), 200) : BORDER);
        String actual = active ? focus.input.text() : value;
        String content = secret ? "*".repeat(actual.length()) : actual;
        canvas.clip(x + 7, y + 2, w - 14, h - 4);
        float offset = 0;
        if (active) {
            float caret = typeface.width(content.substring(0, focus.input.cursor()), BODY);
            if (caret - focus.offset > w - 20) focus.offset = caret - w + 20;
            if (caret < focus.offset) focus.offset = caret;
            offset = Math.max(0, focus.offset);
            float start = typeface.width(content.substring(0, focus.input.selectionStart()), BODY);
            float end = typeface.width(content.substring(0, focus.input.selectionEnd()), BODY);
            if (end > start) canvas.rect(x + 9 + start - offset, y + 5, end - start, h - 10, 1, alpha(accent(), 90));
            if (System.nanoTime() / 500_000_000L % 2 == 0) canvas.rect(x + 9 + caret - offset, y + 7, 1, h - 14, 0, TEXT);
        }
        text(content.isEmpty() && !active ? placeholder : content, x + 9 - offset, y + (h - BODY * 1.45f) / 2, BODY,
                content.isEmpty() && !active ? QUIET : TEXT);
        canvas.unclip();
        hit(id, x, y, w, h, button -> {
            if (button != 0) return;
            if (focus == null || !focus.id.equals(id)) focus = new Focus(field);
            float position = pointerX - x - 9 + focus.offset;
            int index = 0;
            while (index < focus.input.text().length()) {
                int next = focus.input.text().offsetByCodePoints(index, 1);
                String prefix = focus.secret ? "*".repeat(next) : focus.input.text().substring(0, next);
                if (typeface.width(prefix, BODY) > position) break;
                index = next;
            }
            focus.input.position(index, hasShiftDown());
        });
    }

    protected void renderCustom(GuiGraphics graphics) { }
    protected final float logicalWidth() { return viewport().width(); }
    protected final float logicalHeight() { return viewport().height(); }
    protected final float uiX(double x) { return viewport().pointerX(x, width); }
    protected final float uiY(double y) { return viewport().pointerY(y, height); }
    protected final boolean focusedField(String id) { return focus != null && focus.id.equals(id); }
    protected final void clearTextFocus() { focus = null; }

    private float clampScroll(String id, float content, float height) {
        float value = Math.max(0, Math.min(scrolls.getOrDefault(id, 0f), Math.max(0, content - height)));
        scrolls.put(id, value); return value;
    }

    private void scrollbar(float x, float top, float height, float content, float scroll) {
        if (content <= height || height <= 0) return;
        float thumb = Math.max(22, height * height / content);
        float y = top + (height - thumb) * scroll / Math.max(1, content - height);
        canvas.rect(x, y, 2, thumb, 1, 0xFF494858);
    }

    private void title(String title, String description) {
        text(title, layout.contentX(), layout.top(), 21, TEXT);
        fit(description, layout.contentX(), layout.top() + 35, layout.contentWidth(), SMALL, MUTED);
    }

    private void toggleRow(String id, String title, String desc, float x, float y, float w, BooleanSupplier get, Consumer<Boolean> set) {
        text(title, x + 15, y + 9, TEXT);
        fit(desc, x + 15, y + 31, w - 77, SMALL, MUTED);
        canvas.rect(x, y + 61, w, 1, 0, BORDER);
        toggle(id, x + w - 50, y + 24, get, set, layout.top(), layout.bottom());
    }

    private void hud() {
        title(tr("HUD 与信息", "HUD & information"), tr("单独控制显示项，拖动编辑相对屏幕的位置。", "Control visibility and drag elements to position them."));
        HudManager hud = HudManager.get();
        float x = layout.contentX(), top = layout.top() + 73, w = layout.contentWidth();
        float h = layout.bottom() - top - 45;
        float total = (4 + hud.getElements().size()) * 65 + 62;
        float scroll = clampScroll("hud", total, h);
        canvas.clip(x, top, w, h);
        float y = top - scroll;
        toggleRow("hud-visible", tr("显示 HUD", "Show HUD"), tr("在游戏画面显示信息组件", "Display information during gameplay"), x, y, w, hud::isVisible, hud::setVisible);
        y += 65;
        toggleRow("hud-notifications", tr("通知", "Notifications"), tr("模块状态与操作反馈", "Module state and action feedback"), x, y, w, hud::isNotificationsVisible, hud::setNotificationsVisible);
        y += 65;
        for (HudElement element : hud.getElements()) {
            String label = switch (element.getName()) {
                case "Watermark" -> tr("客户端标识", "Watermark"); case "ArrayList" -> tr("启用模块列表", "Active modules");
                case "ArmorStatus" -> tr("护甲状态", "Armor status"); default -> tr("坐标与帧率", "Coordinates & FPS");
            };
            toggleRow("hud:" + element.getName(), label, element.getName(), x, y, w, element::isEnabled, element::setEnabled);
            y += 65;
        }
        if (hud.getByName("Info") instanceof InfoElement info) {
            toggleRow("coordinates", tr("显示坐标", "Coordinates"), "X / Y / Z", x, y, w, info::isCoordinatesVisible, info::setCoordinatesVisible);
            y += 65;
            toggleRow("fps", tr("显示帧率", "Show FPS"), tr("每秒渲染帧数", "Frames per second"), x, y, w, info::isFpsVisible, info::setFpsVisible);
            y += 65;
        }
        slider("module-list-scale", tr("启用模块列表大小", "Active module list size"), x + 5, y, w - 10,
                0.75, 1.75, 0.05, ThemeManager.get()::getModuleListScale,
                value -> ThemeManager.get().setModuleListScale((float) value), top, top + h);
        canvas.unclip();
        scrollbar(x + w - 1, top, h, total, scroll);
        button("hud-editor", tr("编辑 HUD 位置", "Edit HUD positions"), x, layout.bottom() - 31, 160, 31, true, () -> {
            commit(); minecraft.setScreen(new HudEditorScreen(this));
        });
    }

    private void theme() {
        title(tr("颜色与外观", "Color & appearance"), tr("克制的深色面板，主色只用于当前状态和交互。", "Dark surfaces, with accent color reserved for state and interaction."));
        ThemeManager theme = ThemeManager.get();
        float x = layout.contentX() + 1, top = layout.top() + 77, w = layout.contentWidth() - 4;
        float h = layout.bottom() - top;
        float scroll = clampScroll("theme", 615, h);
        canvas.clip(x, top, w, h);
        float y = top - scroll;
        int[] colors = {0xFFA891EC, 0xFF7C9CF5, 0xFF67C6B4, 0xFFB2C475, 0xFFE1B77B, 0xFFDA8796, 0xFF9DABBE};
        text(tr("主色", "ACCENT"), x + 2, y, SMALL, MUTED);
        float swatchY = y + 27;
        for (int i = 0; i < colors.length; i++) {
            int color = colors[i]; float sx = x + 3 + i * 47;
            canvas.rect(sx, swatchY, 33, 24, 5, color);
            if (color == theme.accentStatic()) canvas.border(sx - 3, swatchY - 3, 39, 30, 7, 1, TEXT);
            clippedHit("color:" + i, sx, swatchY, 33, 24, top, top + h, button -> { if (button == 0) { theme.setAccentColor(color); commit(); } });
        }
        y += 85;
        String[] labels = {tr("红", "Red"), tr("绿", "Green"), tr("蓝", "Blue")};
        for (int index = 0; index < 3; index++) {
            int shift = (2 - index) * 8;
            slider("rgb:" + index, labels[index], x + 3, y, w - 10, 0, 255, 1,
                    () -> theme.getAccentColor() >> shift & 255,
                    value -> theme.setAccentColor(theme.getAccentColor() & ~(255 << shift) | (int) value << shift), top, top + h);
            y += 53;
        }
        toggleRow("rainbow", tr("动态主色", "Rainbow accent"), tr("缓慢循环主色", "Cycle the accent over time"), x, y, w, theme::isRainbow, theme::setRainbow);
        y += 76;
        slider("rainbow-speed", tr("循环速度", "Cycle speed"), x + 3, y, w - 10, 0.1, 5, 0.1, theme::getRainbowSpeed,
                value -> theme.setRainbowSpeed((float) value), top, top + h);
        y += 65;
        toggleRow("hud-background", tr("HUD 背景", "HUD background"), tr("给屏幕信息增加底色", "Add a surface behind information"), x, y, w, theme::isHudBackgroundEnabled, theme::setHudBackgroundEnabled);
        y += 76;
        slider("hud-alpha", tr("HUD 背景不透明度", "HUD background opacity"), x + 3, y, w - 10, 0, 1, 0.01, theme::getHudBackgroundAlpha,
                value -> theme.setHudBackgroundAlpha((float) value), top, top + h);
        y += 63;
        text(tr("模块列表配色", "Module list colors"), x + 3, y + 6, TEXT);
        String[] modes = {tr("主题色", "Accent"), tr("白色", "White"), tr("彩虹", "Rainbow")};
        button("list-color", modes[theme.getListMode()], x + w - 140, y, 130, 30, false, () -> {
            theme.setListMode((theme.getListMode() + 1) % modes.length); commit();
        });
        canvas.unclip();
        scrollbar(x + w - 1, top, h, 615, scroll);
    }

    private void preferences() {
        title(tr("界面偏好", "Interface preferences"), tr("调整阅读尺寸、背景与常用操作。", "Adjust reading size, surfaces and everyday controls."));
        ThemeManager theme = ThemeManager.get();
        float x = layout.contentX(), top = layout.top() + 77, w = layout.contentWidth(), h = layout.bottom() - top;
        float scroll = clampScroll("preferences", 475, h);
        canvas.clip(x, top, w, h);
        float y = top - scroll;
        slider("ui-scale", tr("界面缩放（默认 1.0）", "Interface scale (default 1.0)"), x + 5, y, w - 10, 0.45, 1.75, 0.05, theme::getInterfaceScale,
                value -> theme.setInterfaceScale((float) value), top, top + h);
        y += 60;
        slider("backdrop", tr("游戏背景遮罩", "Game backdrop dim"), x + 5, y, w - 10, 0, 0.8, 0.01, theme::getClickGuiBackdropAlpha,
                value -> theme.setClickGuiBackdropAlpha((float) value), top, top + h);
        y += 62;
        slider("panel-opacity", tr("面板不透明度", "Panel opacity"), x + 5, y, w - 10, 0.2, 1, 0.01, theme::getClickGuiPanelAlpha,
                value -> theme.setClickGuiPanelAlpha((float) value), top, top + h);
        y += 62;
        toggleRow("tooltips", tr("悬停说明", "Hover descriptions"), tr("显示模块说明", "Show module descriptions"), x, y, w,
                theme::isModuleTooltipsEnabled, theme::setModuleTooltipsEnabled);
        y += 72;
        toggleRow("category-counts", tr("分类数量", "Category counts"), tr("在分类标题显示模块数量", "Show the number of modules in each category"), x, y, w,
                theme::isCategoryCountsEnabled, theme::setCategoryCountsEnabled);
        y += 72;
        text(tr("界面语言", "Language"), x + 5, y + 4, TEXT);
        button("language", Lang.isEn() ? "English" : "中文", x + w - 120, y, 110, 31, false, () -> {
            theme.setLanguage(Lang.isEn() ? Lang.ZH : Lang.EN); commit();
        });
        y += 60;
        fit(tr("界面缩放不跟随游戏 GUI 缩放，调整后即时生效。", "Interface size is independent of Minecraft GUI scaling."), x + 5, y + 4, w - 10, SMALL, MUTED);
        canvas.unclip();
        scrollbar(x + w - 1, top, h, 475, scroll);
    }

    private void presets() {
        title(tr("配置预设", "Configuration presets"), tr("保存开关、参数与按键，按使用场景切换。", "Save module states, values and bindings for each activity."));
        if (presetsDirty) { presets = PresetManager.list(); presetsDirty = false; }
        float x = layout.contentX(), top = layout.top() + 75, w = layout.contentWidth(), h = layout.bottom() - top - 55;
        float scroll = clampScroll("presets", presets.size() * 54, h);
        canvas.clip(x, top, w, h);
        for (int index = 0; index < presets.size(); index++) {
            String preset = presets.get(index);
            float y = top + index * 54 - scroll;
            if (y + 48 < top || y > top + h) continue;
            canvas.rect(x, y, w, 46, 6, PANEL);
            boolean active = preset.equals(PresetManager.getActivePreset());
            if (active) canvas.rect(x, y + 12, 2, 22, 1, accent());
            fit(preset, x + 14, y + 8, w - 230, BODY, TEXT);
            text(active ? tr("当前预设", "Active preset") : tr("点击应用", "Apply configuration"), x + 14, y + 27, 9, active ? 0xFFBDA9EB : QUIET);
            if (y >= top && y + 46 <= top + h) {
                button("apply:" + preset, tr("应用", "Apply"), x + w - 163, y + 9, 66, 28, false, () -> {
                    status = PresetManager.apply(preset) ? tr("已应用 ", "Applied ") + preset : tr("预设应用失败", "Could not apply preset");
                });
                button("delete:" + preset, preset.equals(deletePreset) ? tr("确认删除", "Confirm") : tr("删除", "Delete"), x + w - 86, y + 9, 76, 28, false, () -> {
                    if (!preset.equals(deletePreset)) { deletePreset = preset; return; }
                    status = PresetManager.delete(preset) ? tr("预设已删除", "Preset deleted") : tr("删除失败", "Could not delete preset");
                    deletePreset = null; presetsDirty = true;
                });
            }
        }
        canvas.unclip();
        if (presets.isEmpty()) text(tr("暂无预设，在下方保存当前配置。", "No presets yet. Save your current configuration below."), x + 14, top + 30, MUTED);
        float y = layout.bottom() - 34;
        field("preset-name", presetName, tr("新预设名称", "New preset name"), x, y, w - 135, 32, 32, value -> presetName = value);
        button("save-preset", tr("保存当前配置", "Save current"), x + w - 122, y, 122, 32, true, () -> {
            status = PresetManager.save(presetName) ? tr("预设已保存", "Preset saved") : tr("请使用有效名称", "Choose a valid name");
            presetsDirty = true;
        });
    }

    private void commandBlock() {
        title(tr("命令方块额外选项", "Command block options"), tr("设置名称与重复执行行为，需要世界的命令权限。", "Set the name and execution behavior using the world's command permissions."));
        float x = layout.contentX(), y = layout.top() + 85, w = layout.contentWidth();
        text(tr("自定义名称", "Custom name"), x + 3, y, TEXT);
        field("command-name", commandName, tr("名称", "Name"), x, y + 28, w, 32, 128, value -> commandName = value);
        toggleRow("command-execution", tr("记录本刻执行", "Track execution tick"),
                tr("关闭后允许同一刻重复执行命令方块", "Disable to allow multiple executions in the same tick"),
                x, y + 90, w, () -> commandUpdates, value -> commandUpdates = value);
        button("command-apply", tr("应用到命令方块", "Apply to command block"), x, y + 180, 190, 33, true, () -> {
            if (minecraft.player == null || commandBlock == null || !minecraft.player.hasPermissions(2)) {
                status = tr("需要命令权限才能修改此方块", "Command permission is required"); return;
            }
            var name = new com.google.gson.JsonObject(); name.addProperty("text", commandName);
            var data = new net.minecraft.nbt.CompoundTag();
            data.putString("CustomName", name.toString()); data.putBoolean("UpdateLastExecution", commandUpdates);
            var pos = commandBlock.getBlockPos();
            minecraft.player.connection.sendCommand("data merge block " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " " + data);
            status = tr("已发送修改请求", "Update requested");
        });
    }

    private void footer() {
        float x = layout.contentX(), y = layout.y() + layout.height() - 29;
        canvas.rect(x, y - 10, layout.contentWidth(), 1, 0, BORDER);
        String note = status.isEmpty() ? tr("Ctrl+F 搜索   ·   中键绑定   ·   ESC 返回", "Ctrl+F Search   ·   Middle click Bind   ·   ESC Back") : status;
        fit(note, x, y, layout.contentWidth() - 155, 10, MUTED);
        String label = "Basalt " + BasaltClient.displayVersion();
        text(label, x + layout.contentWidth() - typeface.width(label, 10), y, 10, QUIET);
    }

    private void tooltip(long now) {
        if (!ThemeManager.get().isModuleTooltipsEnabled() || tooltip == null) { hoverKey = ""; return; }
        if (!tooltip.equals(hoverKey)) { hoverKey = tooltip; hoverSince = now; return; }
        if (now - hoverSince < 650_000_000L) return;
        List<String> lines = typeface.wrap(tooltip, SMALL, 280);
        float x = Math.min(pointerX + 15, viewport.width() - 310);
        float y = Math.min(pointerY + 17, viewport.height() - lines.size() * 17 - 25);
        canvas.rect(x, y, 300, lines.size() * 17 + 16, 7, 0xFF242631);
        canvas.border(x, y, 300, lines.size() * 17 + 16, 7, 1, BORDER);
        for (String line : lines) { text(line, x + 10, y + 6, SMALL, TEXT); y += 17; }
    }

    private void bindingOverlay() {
        canvas.rect(0, 0, viewport.width(), viewport.height(), 0, 0x80000000);
        float x = viewport.width() / 2 - 200, y = viewport.height() / 2 - 65;
        canvas.rect(x, y, 400, 130, 11, 0xFF20212A);
        canvas.border(x, y, 400, 130, 11, 1, BORDER);
        text(tr("按下要绑定的按键", "Press a key to bind"), x + 24, y + 20, 18, TEXT);
        text(bindingModule != null ? Lang.moduleDisplayName(bindingModule) : Lang.settingName(bindingSetting), x + 24, y + 58, BODY, MUTED);
        text(tr("ESC 取消  ·  Delete 清除绑定", "ESC Cancel  ·  Delete Clear binding"), x + 24, y + 92, SMALL, QUIET);
    }

    private void renderHudEditor() {
        canvas.rect(0, 0, viewport.width(), viewport.height(), 0, 0x600C0D12);
        List<HudElement> elements = HudManager.get().getElements();
        for (HudElement element : elements) {
            element.updatePosition(width, height);
            float x = element.getX() * viewport.width() / width, y = element.getY() * viewport.height() / height;
            float w = Math.max(120, element.getWidth() * viewport.width() / width);
            float h = Math.max(32, element.getHeight() * viewport.height() / height);
            canvas.rect(x, y, w, h, 5, 0xD5191B24);
            canvas.border(x, y, w, h, 5, 1, element.isEnabled() ? accent() : QUIET);
            canvas.clip(x + 4, y + 3, w - 8, h - 6);
            hudPreview(element, x + 8, y + 4, w - 16, h - 8);
            canvas.unclip();
            if (contains(x, y, w, h) || hudDragging == element) {
                float labelY = y < 28 ? y + h + 4 : y - 22;
                canvas.rect(x, labelY, typeface.width(element.getName(), SMALL) + 16, 21, 4, 0xF52A2C38);
                text(element.getName(), x + 8, labelY + 2, SMALL, TEXT);
            }
            hit("hud-drag:" + element.getName(), x, y, w, h, button -> {
                if (button == 1) { element.toggle(); return; }
                if (button == 0) { hudDragging = element; hudOffsetX = pointerX - x; hudOffsetY = pointerY - y; }
            });
        }
        float w = Math.min(580, viewport.width() - 30), x = (viewport.width() - w) / 2;
        canvas.rect(x, viewport.height() - 55, w, 36, 7, 0xF51D1F29);
        text(tr("拖动调整位置  ·  右键显示或隐藏  ·  ESC 保存返回", "Drag to move  ·  Right click to show/hide  ·  ESC Save & back"), x + 16, viewport.height() - 48, SMALL, TEXT);
    }

    private void hudPreview(HudElement element, float x, float y, float w, float h) {
        int color = element.isEnabled() ? TEXT : MUTED;
        if (element instanceof InfoElement info) {
            if (info.isCoordinatesVisible()) {
                String coords = minecraft.player == null ? "XYZ  128.0  64.0  -256.0" : String.format(Locale.ROOT, "XYZ  %.1f  %.1f  %.1f",
                        minecraft.player.getX(), minecraft.player.getY(), minecraft.player.getZ());
                fit(coords, x, y, w, BODY, color); y += 21;
            }
            if (info.isFpsVisible()) fit("FPS  " + minecraft.getFps(), x, y, w, BODY, color);
            if (!info.isCoordinatesVisible() && !info.isFpsVisible()) fit(tr("未选择信息项", "No information selected"), x, y, w, SMALL, MUTED);
            return;
        }
        if (element.getName().equals("ArrayList")) {
            List<String> names = Modules.get().getAll().stream().filter(Module::isEnabled).map(Lang::moduleDisplayName)
                    .sorted(java.util.Comparator.comparingDouble((String value) -> typeface.width(value, BODY)).reversed()).toList();
            if (names.isEmpty()) names = List.of(tr("启用模块后在这里显示", "Enabled modules appear here"));
            for (int i = 0; i < names.size() && i * 21 < h; i++) {
                canvas.rect(x, y + i * 21 + 3, 2, 15, 1, ThemeManager.get().listColor(i));
                fit(names.get(i), x + 7, y + i * 21, w - 8, BODY, color);
            }
            return;
        }
        if (element.getName().equals("ArmorStatus")) {
            String[] labels = {tr("头盔", "Head"), tr("胸甲", "Chest"), tr("护腿", "Legs"), tr("靴子", "Feet")};
            net.minecraft.world.entity.EquipmentSlot[] slots = {net.minecraft.world.entity.EquipmentSlot.HEAD,
                    net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET};
            float cell = w / 4;
            for (int i = 0; i < 4; i++) {
                float cx = x + i * cell;
                fit(labels[i], cx + 3, y, cell - 6, SMALL, color);
                var stack = minecraft.player == null ? net.minecraft.world.item.ItemStack.EMPTY : minecraft.player.getItemBySlot(slots[i]);
                float durability = stack.isDamageableItem() ? 1f - (float) stack.getDamageValue() / stack.getMaxDamage() : 0;
                canvas.rect(cx + 3, y + Math.min(h - 5, 22), Math.max(1, cell - 7), 3, 1, BORDER);
                if (durability > 0) canvas.rect(cx + 3, y + Math.min(h - 5, 22), (cell - 7) * durability, 3, 1, accent());
            }
            return;
        }
        fit("Basalt  " + BasaltClient.displayVersion(), x, y, w, Math.min(18, h / 1.45f), color);
    }

    private void pointer(double x, double y) {
        viewport = viewport();
        pointerX = viewport.pointerX(x, width); pointerY = viewport.pointerY(y, height);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        pointer(x, y);
        if (bindingModule != null || bindingSetting != null) {
            if (bindingModule != null && button >= 0 && button <= GLFW.GLFW_MOUSE_BUTTON_LAST) {
                bindingModule.setKey(MouseEvent.encode(button)); bindingModule = null; commit();
            }
            return true;
        }
        boolean textHit = fields.stream().anyMatch(field -> field.box.contains(pointerX, pointerY));
        if (!textHit) { focus = null; commit(); }
        for (int index = hits.size() - 1; index >= 0; index--) {
            Hit hit = hits.get(index);
            if (!hit.box.contains(pointerX, pointerY)) continue;
            hit.click.accept(button);
            if (button == 0 && hit.drag != null) dragging = hit;
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        pointer(x, y);
        if (hudDragging != null && button == 0) {
            int hx = Math.round((pointerX - hudOffsetX) * width / viewport.width());
            int hy = Math.round((pointerY - hudOffsetY) * height / viewport.height());
            hudDragging.dragTo(hx, hy, width, height); return true;
        }
        if (dragging != null && button == 0) { dragging.drag.accept(pointerX); return true; }
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        dragging = null; hudDragging = null; commit(); return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        pointer(x, y);
        if (page == Page.MODULES && overview != null && bindingModule == null && bindingSetting == null) {
            if (hasShiftDown() || horizontal != 0) overviewScroll += (float) (horizontal != 0 ? -horizontal : -vertical) * 65;
            else for (var entry : categoryBoxes.entrySet()) {
                if (entry.getValue().contains(pointerX, pointerY)) {
                    category = entry.getKey();
                    String id = "category:" + entry.getKey();
                    scrolls.put(id, Math.max(0, scrolls.getOrDefault(id, 0f) - (float) vertical * 52)); break;
                }
            }
            focus = null; return true;
        }
        if (layout == null || page == Page.HUD_EDITOR || bindingModule != null || bindingSetting != null
                || !new UiPanelLayout.Box(layout.contentX(), layout.top(), layout.contentWidth(), layout.bottom() - layout.top()).contains(pointerX, pointerY)) return true;
        String id = switch (page) {
            case MODULES, MODULE_SETTINGS -> "settings";
            case HUD -> "hud"; case THEME -> "theme"; case PRESETS -> "presets"; default -> "preferences";
        };
        focus = null;
        scrolls.put(id, Math.max(0, scrolls.getOrDefault(id, 0f) - (float) vertical * 38));
        return true;
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        if (focus != null && !Character.isISOControl(character)) {
            focus.input.insert(String.valueOf(character)); focus.change.accept(focus.input.text()); return true;
        }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (bindingModule != null || bindingSetting != null) return captureBinding(key);
        boolean ctrl = hasControlDown(), shift = hasShiftDown();
        if (page != Page.CUSTOM && ctrl && key == GLFW.GLFW_KEY_F) {
            page = Page.MODULES;
            Field searchField = fields.stream().filter(field -> field.id.equals("search")).findFirst()
                    .orElse(new Field("search", new UiPanelLayout.Box(0, 0, 0, 0), search.text(), 100, search::set, false));
            focus = new Focus(searchField); focus.input.all(); return true;
        }
        if (focus != null) {
            UiTextInput input = focus.input;
            switch (key) {
                case GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> { focus = null; commit(); return true; }
                case GLFW.GLFW_KEY_BACKSPACE -> input.backspace(ctrl);
                case GLFW.GLFW_KEY_DELETE -> input.delete(ctrl);
                case GLFW.GLFW_KEY_LEFT -> input.move(-1, shift, ctrl);
                case GLFW.GLFW_KEY_RIGHT -> input.move(1, shift, ctrl);
                case GLFW.GLFW_KEY_HOME -> input.position(0, shift);
                case GLFW.GLFW_KEY_END -> input.position(input.text().length(), shift);
                case GLFW.GLFW_KEY_A -> { if (ctrl) input.all(); }
                case GLFW.GLFW_KEY_C -> { if (ctrl && !focus.secret) minecraft.keyboardHandler.setClipboard(input.selection()); }
                case GLFW.GLFW_KEY_X -> { if (ctrl && !focus.secret) { minecraft.keyboardHandler.setClipboard(input.selection()); input.insert(""); } }
                case GLFW.GLFW_KEY_V -> { if (ctrl) input.insert(minecraft.keyboardHandler.getClipboard()); }
                case GLFW.GLFW_KEY_TAB -> { focusNext(shift); return true; }
                default -> { return true; }
            }
            focus.change.accept(input.text()); return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_RIGHT_SHIFT) { onClose(); return true; }
        if (key == GLFW.GLFW_KEY_TAB) { focusNext(shift); return true; }
        if (key == GLFW.GLFW_KEY_PAGE_DOWN || key == GLFW.GLFW_KEY_PAGE_UP) {
            String id = page == Page.MODULES ? "category:" + category : page == Page.MODULE_SETTINGS ? "settings" : page == Page.INTERFACE ? "preferences" : page.name().toLowerCase(Locale.ROOT);
            scrolls.merge(id, key == GLFW.GLFW_KEY_PAGE_DOWN ? 220f : -220f, Float::sum); return true;
        }
        return true;
    }

    private void focusNext(boolean backwards) {
        if (fields.isEmpty()) return;
        int index = -1;
        for (int i = 0; i < fields.size(); i++) if (focus != null && fields.get(i).id.equals(focus.id)) index = i;
        focus = new Focus(fields.get(Math.floorMod(index + (backwards ? -1 : 1), fields.size())));
        focus.input.all();
    }

    private boolean captureBinding(int key) {
        if (key == GLFW.GLFW_KEY_UNKNOWN) return true;
        if (key == GLFW.GLFW_KEY_ESCAPE) { bindingModule = null; bindingSetting = null; return true; }
        int next = key == GLFW.GLFW_KEY_DELETE || key == GLFW.GLFW_KEY_BACKSPACE ? -1 : key;
        if (bindingModule != null) {
            if (next >= 0 && MacroManager.get().isKeyBound(next)) { status = tr("该按键已用于聊天宏", "This key belongs to a chat macro"); return true; }
            bindingModule.setKey(next); bindingModule = null;
        } else if (KeybindSetting.isValidKey(next)) { bindingSetting.set(next); bindingSetting = null; }
        commit(); return true;
    }

    private void commit() { ConfigManager.save(); }

    @Override
    public void onClose() { commit(); minecraft.setScreen(parent); }

    @Override
    public void removed() {
        dragging = null; focus = null; hudDragging = null; fields.clear(); hits.clear();
        if (page == Page.HUD_EDITOR) HudEditorScreen.setIndependentActive(false);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partial) { }

    @Override
    public boolean isPauseScreen() { return false; }
}
