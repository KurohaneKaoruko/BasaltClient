package mc.basalt.client.system.modules.render;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.ModeSetting;

/** Only the lightmap changes. User options, active effects and cached chunk lighting stay intact. */
public class Fullbright extends Module {
    private enum Filter { OFF, GAMMA, NIGHT_VISION, WHITE }
    private static volatile Filter active = Filter.OFF;
    private final ModeSetting mode = new ModeSetting("模式", "Gamma", new String[]{"Gamma", "药水", "Luminance"},
            null, value -> { if (isEnabled()) apply(value); });

    public Fullbright() {
        super("Fullbright", "夜视", "Gamma 提亮暗部，药水模拟夜视，Luminance 全亮。保留原有亮度和药效。", Category.Render);
        addSetting(mode);
    }

    @Override public void onEnable() { apply(mode.get()); }
    @Override public void onDisable() { active = Filter.OFF; }

    private static void apply(String mode) {
        active = switch (mode) {
            case "Gamma" -> Filter.GAMMA;
            case "药水" -> Filter.NIGHT_VISION;
            case "Luminance" -> Filter.WHITE;
            default -> Filter.OFF;
        };
    }

    /** Packed ABGR, one pass over the 16 x 16 lightmap. Native XRay takes precedence only while active. */
    public static int lightColor(int color) {
        Filter filter = active;
        if (BasaltClient.XRAY_ENABLED || filter == Filter.WHITE) return color | 0xFFFFFF;
        if (filter == Filter.OFF) return color;
        int r = color & 255, g = color >>> 8 & 255, b = color >>> 16 & 255;
        if (filter == Filter.GAMMA) {
            r = brighten(r); g = brighten(g); b = brighten(b);
        } else {
            // Normalize the brightest channel like night vision, keeping the dimension's tint.
            int max = Math.max(r, Math.max(g, b));
            if (max == 0) return color | 0xFFFFFF;
            r = r * 255 / max; g = g * 255 / max; b = b * 255 / max;
        }
        return color & 0xFF000000 | b << 16 | g << 8 | r;
    }

    private static int brighten(int channel) {
        float dark = 1 - channel / 255f;
        return Math.round(255 * (1 - dark * dark * dark * dark));
    }
}
