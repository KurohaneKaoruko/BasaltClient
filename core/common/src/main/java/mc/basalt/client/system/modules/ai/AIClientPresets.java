package mc.basalt.client.system.modules.ai;

import java.util.List;
import java.util.Map;

/** Public request-identity templates for relays that identify common agent clients. */
public final class AIClientPresets {
    public record Preset(String id, String name, String profile, String userAgent, String title, String referer) { }

    private static final List<Preset> PRESETS = List.of(
            new Preset("basalt", "Basalt Client", "basalt-client",
                    "BasaltClient/1.0 (+https://github.com/kurohanekaoruko/BasaltClient)", "Basalt Client",
                    "https://github.com/kurohanekaoruko/BasaltClient"),
            new Preset("opencode", "OpenCode", "opencode", "opencode/1.19.6", "OpenCode", "https://opencode.ai"),
            new Preset("codex", "Codex", "codex", "codex_cli_rs/0.172.0", "Codex", "https://openai.com/codex"),
            new Preset("claude-code", "Claude Code", "claude-code", "claude-cli/2.1.332 (external, cli)",
                    "Claude Code", "https://claude.ai/code"));

    private AIClientPresets() { }

    public static List<Preset> all() { return PRESETS; }

    public static Preset find(String id) {
        return PRESETS.stream().filter(preset -> preset.id.equals(id)).findFirst().orElse(null);
    }

    public static String detect(Map<String, String> fields) {
        for (Preset preset : PRESETS) {
            if (preset.profile.equals(fields.get("profile")) && preset.userAgent.equals(fields.get("userAgent"))
                    && preset.title.equals(fields.get("xTitle")) && preset.referer.equals(fields.get("httpReferer"))
                    && fields.getOrDefault("extraHeaderName", "").isEmpty()
                    && fields.getOrDefault("extraHeaderValue", "").isEmpty()) return preset.id;
        }
        return "custom";
    }

    public static void apply(Preset preset, Map<String, String> fields) {
        if (preset == null) throw new IllegalArgumentException("Unknown AI client preset.");
        fields.put("profile", preset.profile);
        fields.put("userAgent", preset.userAgent);
        fields.put("xTitle", preset.title);
        fields.put("httpReferer", preset.referer);
        fields.put("extraHeaderName", "");
        fields.put("extraHeaderValue", "");
    }
}
