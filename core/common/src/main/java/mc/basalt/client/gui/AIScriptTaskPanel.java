package mc.basalt.client.gui;

import mc.basalt.client.system.modules.ai.AIScriptCatalog;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Catalog-driven subcomponent, not a screen. Keep one instance per selected account's draft. */
public final class AIScriptTaskPanel {
    /** Adapter to the owning screen's existing canvas and input handling. Coordinates are logical UI units. */
    public interface Renderer {
        /** Return the bottom Y, including wrapping. Measure without drawing or registering input when draw=false. */
        float paragraph(String text, float x, float y, float width, int size, boolean warning, boolean draw);
        /** A 30-unit-high task button; the component calls this only when drawing. */
        void button(String id, String label, float x, float y, float width, boolean selected, Runnable clicked);
        /** A label and numeric input within 55 units; hint is suitable for the existing hover tooltip. */
        void field(String id, String label, String value, String hint, float x, float y, float width, int maxLength, Consumer<String> changed);
    }

    private final Map<String, Map<String, String>> drafts = new LinkedHashMap<>();
    private String kind = AIScriptCatalog.all().get(0).kind();

    public AIScriptCatalog.Definition selected() { return AIScriptCatalog.require(kind); }
    public void select(String kind) {
        AIScriptCatalog.Definition definition = AIScriptCatalog.require(kind);
        if (definition.legacy()) throw new IllegalArgumentException("Compatibility-only script is not selectable");
        this.kind = kind;
    }
    public String value(String key) { selected().parameter(key); return draft().get(key); }
    public void value(String key, String value) { selected().parameter(key); draft().put(key, value == null ? "" : value); }
    public Map<String, String> values() { return Map.copyOf(draft()); }
    public AIScriptCatalog.Values parsed() { return selected().parse(draft()); }
    public void reset() { drafts.put(kind, new LinkedHashMap<>(selected().defaults())); }

    /** Account identity is always explicit; this component never decides foreground/background permissions. */
    public float directory(Renderer renderer, float x, float y, float width, String accountName, boolean accountSelected, boolean chinese, boolean draw) {
        String warning = !accountSelected || accountName == null || accountName.isBlank()
                ? chinese ? "尚未选择可用账号；请先在左上角选择本次执行的账号。" : "No account selected. Choose the executing account in the upper-left first."
                : (chinese ? "将操作所选账号：" : "Controls selected account: ") + accountName
                + (chinese ? "。前台或后台不会改变任务归属。" : ". Foreground/background does not change task ownership.");
        y = renderer.paragraph(warning, x, y, width, 11, true, draw) + 12;
        int columns = width >= 420 ? 2 : 1;
        float cell = (width - (columns - 1) * 8) / columns;
        int index = 0;
        for (AIScriptCatalog.Definition definition : AIScriptCatalog.all()) {
            float bx = x + (index % columns) * (cell + 8), by = y + (index / columns) * 38;
            if (draw) renderer.button("ai-script-kind:" + definition.kind(), definition.name().get(chinese), bx, by, cell,
                    definition.kind().equals(kind), () -> select(definition.kind()));
            index++;
        }
        y += ((index + columns - 1) / columns) * 38 + 3;
        y = renderer.paragraph(selected().help().get(chinese), x, y, width, 11, false, draw) + 8;
        return renderer.paragraph(selected().safety().get(chinese), x, y, width, 10, true, draw) + 12;
    }

    /** Common numeric fields fit on one row on a wide panel; ore/base/storage controls stay caller-owned. */
    public float parameters(Renderer renderer, float x, float y, float width, boolean chinese, boolean draw) {
        int columns = width >= 600 ? 3 : width >= 380 ? 2 : 1;
        float cell = (width - (columns - 1) * 8) / columns;
        Map<String, String> values = draft();
        int index = 0;
        for (AIScriptCatalog.IntParameter parameter : selected().parameters()) {
            float fx = x + (index % columns) * (cell + 8), fy = y + (index / columns) * 65;
            if (draw) renderer.field("ai-script-value:" + kind + ":" + parameter.key(), parameter.label(chinese), value(parameter.key()),
                    parameter.hint(chinese), fx, fy, cell, 10, value -> values.put(parameter.key(), value == null ? "" : value));
            index++;
        }
        return y + ((index + columns - 1) / columns) * 65;
    }

    private Map<String, String> draft() { return drafts.computeIfAbsent(kind, ignored -> new LinkedHashMap<>(selected().defaults())); }
}
