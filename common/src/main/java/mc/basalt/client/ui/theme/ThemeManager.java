package mc.basalt.client.ui.theme;

import java.awt.Color;

/**
 * 客户端主题系统：主色调、彩虹模式、模块列表样式、HUD 背景等个性化设置。
 * 由 ConfigManager 持久化，渲染层每帧读取。
 */
public final class ThemeManager {
    private static final ThemeManager INSTANCE = new ThemeManager();

    /** 模块列表配色模式。 */
    public static final int LIST_ACCENT = 0;
    public static final int LIST_WHITE = 1;
    public static final int LIST_RAINBOW = 2;

    private int accentColor = 0xFFA060F0;
    private boolean rainbow = false;
    private float rainbowSpeed = 1.0f;
    private int listMode = LIST_ACCENT;
    private boolean hudBackground = true;
    private float hudBackgroundAlpha = 0.50f;
    private boolean onlyEnabledModules;
    private boolean moduleTooltips = true;
    private boolean categoryCounts = true;
    private float clickGuiBackdropAlpha = 0.39f;
    private float clickGuiPanelAlpha = 0.66f;
    private String language = "zh";
    private float interfaceScale = 1f;
    private float moduleListScale = 1f;

    private ThemeManager() {
    }

    public static ThemeManager get() {
        return INSTANCE;
    }

    /** 当前主题色（彩虹模式下返回循环色）。 */
    public int accent() {
        return rainbow ? chroma(0) : accentColor;
    }

    /** 静态主题色（不受彩虹模式影响）。 */
    public int accentStatic() {
        return accentColor;
    }

    /** 彩虹循环色，offset 用于错开相位。 */
    public int chroma(float offsetMs) {
        float cycle = 6000f / Math.max(0.1f, rainbowSpeed);
        float t = ((System.currentTimeMillis() + (long) offsetMs) % (long) cycle) / cycle;
        return 0xFF000000 | Color.HSBtoRGB(t, 0.65f, 1.0f);
    }

    /** 列表条目颜色（按列表配色模式）。 */
    public int listColor(int index) {
        return switch (listMode) {
            case LIST_WHITE -> 0xFFFFFFFF;
            case LIST_RAINBOW -> chroma(index * 120L);
            default -> accent();
        };
    }

    /** HUD 背景色（按背景开关与透明度）。 */
    public int hudBackground() {
        if (!hudBackground) {
            return 0;
        }
        int alpha = (int) (Math.max(0f, Math.min(1f, hudBackgroundAlpha)) * 255);
        return (alpha << 24);
    }

    public int getAccentColor() {
        return accentColor;
    }

    public void setAccentColor(int accentColor) {
        this.accentColor = 0xFF000000 | (accentColor & 0xFFFFFF);
    }

    public boolean isRainbow() {
        return rainbow;
    }

    public void setRainbow(boolean rainbow) {
        this.rainbow = rainbow;
    }

    public float getRainbowSpeed() {
        return rainbowSpeed;
    }

    public void setRainbowSpeed(float rainbowSpeed) {
        if (!Float.isFinite(rainbowSpeed)) {
            throw new IllegalArgumentException("Rainbow speed must be finite");
        }
        this.rainbowSpeed = Math.max(0.1f, Math.min(5.0f, rainbowSpeed));
    }

    public int getListMode() {
        return listMode;
    }

    public void setListMode(int listMode) {
        this.listMode = Math.max(LIST_ACCENT, Math.min(LIST_RAINBOW, listMode));
    }

    public boolean isHudBackgroundEnabled() {
        return hudBackground;
    }

    public void setHudBackgroundEnabled(boolean hudBackground) {
        this.hudBackground = hudBackground;
    }

    public float getHudBackgroundAlpha() {
        return hudBackgroundAlpha;
    }

    public void setHudBackgroundAlpha(float hudBackgroundAlpha) {
        if (!Float.isFinite(hudBackgroundAlpha)) {
            throw new IllegalArgumentException("HUD background alpha must be finite");
        }
        this.hudBackgroundAlpha = Math.max(0f, Math.min(1f, hudBackgroundAlpha));
    }

    public boolean isOnlyEnabledModules() {
        return onlyEnabledModules;
    }

    public void setOnlyEnabledModules(boolean onlyEnabledModules) {
        this.onlyEnabledModules = onlyEnabledModules;
    }

    public boolean isModuleTooltipsEnabled() {
        return moduleTooltips;
    }

    public void setModuleTooltipsEnabled(boolean moduleTooltips) {
        this.moduleTooltips = moduleTooltips;
    }

    public boolean isCategoryCountsEnabled() {
        return categoryCounts;
    }

    public void setCategoryCountsEnabled(boolean categoryCounts) {
        this.categoryCounts = categoryCounts;
    }

    public float getClickGuiBackdropAlpha() {
        return clickGuiBackdropAlpha;
    }

    public void setClickGuiBackdropAlpha(float clickGuiBackdropAlpha) {
        if (!Float.isFinite(clickGuiBackdropAlpha)) {
            throw new IllegalArgumentException("ClickGUI backdrop alpha must be finite");
        }
        this.clickGuiBackdropAlpha = Math.max(0f, Math.min(0.8f, clickGuiBackdropAlpha));
    }

    public float getClickGuiPanelAlpha() {
        return clickGuiPanelAlpha;
    }

    public void setClickGuiPanelAlpha(float clickGuiPanelAlpha) {
        if (!Float.isFinite(clickGuiPanelAlpha)) {
            throw new IllegalArgumentException("ClickGUI panel alpha must be finite");
        }
        this.clickGuiPanelAlpha = Math.max(0.2f, Math.min(1f, clickGuiPanelAlpha));
    }

    public String getLanguage() {
        return language;
    }

    public float getInterfaceScale() {
        return interfaceScale;
    }

    public void setInterfaceScale(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Interface scale must be finite");
        interfaceScale = Math.max(0.45f, Math.min(1.75f, value));
    }

    public float getModuleListScale() { return moduleListScale; }

    public void setModuleListScale(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Module list scale must be finite");
        moduleListScale = Math.max(0.75f, Math.min(1.75f, value));
    }

    public void setLanguage(String language) {
        if (!"zh".equals(language) && !"en".equals(language)) {
            throw new IllegalArgumentException("Unsupported language: " + language);
        }
        this.language = language;
    }
}
