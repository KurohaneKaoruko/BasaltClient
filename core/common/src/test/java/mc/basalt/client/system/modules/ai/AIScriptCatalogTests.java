package mc.basalt.client.system.modules.ai;

import mc.basalt.client.gui.AIScriptTaskPanel;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Pure-Java metadata/form checks; also included by AIScriptTests. */
public final class AIScriptCatalogTests {
    private static int checks;
    private AIScriptCatalogTests() { }
    public static void main(String[] args) { System.out.println("AI script catalog checks passed: " + run()); }
    static int run() {
        checks = 0;
        metadata(); form();
        return checks;
    }

    private static void metadata() {
        var kinds = new HashSet<String>();
        for (var definition : AIScriptCatalog.registered()) {
            check(kinds.add(definition.kind()) && AIScriptCatalog.require(definition.kind()) == definition, "Kinds are unique, stable and indexed");
            check(!definition.name().zh().isBlank() && !definition.name().en().isBlank()
                    && !definition.help().zh().isBlank() && !definition.help().en().isBlank()
                    && !definition.safety().zh().isBlank() && !definition.safety().en().isBlank(), "Task names, help and safety are bilingual");
            check(definition.parameters().size() == 3 && definition.defaults().size() == 3, "Every routine defines the complete bounded numeric form");
            var parsed = definition.parse(definition.defaults());
            check(definition.validate(parsed.radius(), parsed.limit(), parsed.seconds()).equals(parsed), "All defaults satisfy production validation");
            for (var parameter : definition.parameters()) {
                check(parameter.validate(parameter.minimum()) == parameter.minimum() && parameter.validate(parameter.maximum()) == parameter.maximum(), "Range endpoints are inclusive");
                check(parameter.parse(" " + parameter.defaultValue() + " ") == parameter.defaultValue(), "Form parsing trims integer input");
                for (String invalid : new String[] {null, "", "1.5", "NaN", "2147483648", Integer.toString(parameter.minimum() - 1), Integer.toString(parameter.maximum() + 1)})
                    rejected(() -> parameter.parse(invalid), "Invalid or unbounded values fail closed");
                check(parameter.label(false).contains(parameter.minimum() + "–" + parameter.maximum())
                        && parameter.hint(true).contains(Integer.toString(parameter.defaultValue())), "UI labels and hints use the validated bounds/defaults");
            }
            try { definition.defaults().put("radius", "1"); throw new AssertionError("Mutable catalog defaults"); }
            catch (UnsupportedOperationException expected) { check(true, "Defaults cannot mutate the catalog"); }
        }
        check(kinds.containsAll(List.of("mine_selected", "mine_ores", "chop_trees", "collect_items", "survey_area", "defend_area", "farm_crops", "plant_crops", "watch_drops")), "All deterministic routines and the legacy entrypoint remain registered");
        check(AIScriptCatalog.all().stream().noneMatch(AIScriptCatalog.Definition::legacy)
                && AIScriptCatalog.require("mine_ores").legacy(), "Compatibility kinds validate but do not duplicate GUI choices");
        check(AIScriptCatalog.require("mine_selected").requiresMiningSettings()
                && !AIScriptCatalog.require("survey_area").requiresMiningSettings(), "Only the existing expedition asks for mining authorization");
        rejected(() -> AIScriptCatalog.require("arbitrary_code"), "No arbitrary script evaluation");
        rejected(() -> AIScriptCatalog.require(null), "No implicit task for a missing kind");
        rejected(() -> AIScriptCatalog.require("collect_items").parse(Map.of()), "Missing fields are not silently interpreted as permission to run");
    }

    private static void form() {
        var panel = new AIScriptTaskPanel();
        var otherAccount = new AIScriptTaskPanel();
        var renderer = new Capture();
        float directoryBottom = panel.directory(renderer, 0, 0, 640, "SelectedAccount", true, false, true);
        check(renderer.buttons.size() == AIScriptCatalog.all().size() && renderer.text.stream().anyMatch(text -> text.contains("SelectedAccount")), "Directory is metadata-driven and always names the selected account");
        check(directoryBottom > 0 && renderer.text.stream().anyMatch(text -> text.contains(panel.selected().help().en())), "Directory explains the selected task");
        renderer = new Capture();
        panel.directory(renderer, 0, 0, 640, "", false, false, true);
        check(renderer.text.get(0).contains("No account selected"), "Missing account is an explicit warning, not a hidden restriction");
        renderer.buttons.get("ai-script-kind:chop_trees").run();
        check(panel.selected().name().zh().equals("自动砍树") && panel.parsed().equals(new AIScriptCatalog.Values(8, 16, 600))
                && !panel.selected().requiresMiningSettings(), "Tree task is visible with its own defaults and no ore form");
        renderer.buttons.get("ai-script-kind:survey_area").run();
        check(panel.selected().kind().equals("survey_area") && panel.parsed().limit() == 4, "Task selection loads its own actual defaults");
        float fieldsBottom = panel.parameters(renderer, 0, 0, 640, false, true);
        check(fieldsBottom == 65 && renderer.fields.size() == 3, "Wide numeric forms use one compact row, leaving launch controls visible");
        renderer.fields.get("ai-script-value:survey_area:radius").accept("9");
        check(panel.parsed().radius() == 9, "Numeric form changes reach validated task inputs");
        Consumer<String> oldSurveyInput = renderer.fields.get("ai-script-value:survey_area:limit");
        panel.select("collect_items");
        oldSurveyInput.accept("7");
        check(panel.parsed().limit() == 16, "Late input from an old task cannot modify the newly selected task");
        panel.value("limit", "123"); panel.select("survey_area");
        check(panel.parsed().radius() == 9 && panel.parsed().limit() == 7, "Each task keeps its own draft instead of inheriting incompatible ranges");
        check(otherAccount.selected().kind().equals("mine_selected") && otherAccount.value("radius").equals("64"), "Component instances do not share account drafts");
        panel.value("limit", "999"); rejected(panel::parsed, "Launch uses catalog validation, not merely numeric input widgets");
        panel.reset(); check(panel.parsed().limit() == 4, "Reset restores catalog defaults");
        rejected(() -> panel.select("mine_ores"), "Legacy API compatibility does not create an extra task button");
        renderer = new Capture();
        panel.directory(renderer, 0, 0, 320, "SelectedAccount", true, true, false);
        panel.parameters(renderer, 0, 0, 320, true, false);
        check(renderer.buttons.isEmpty() && renderer.fields.isEmpty(), "Measurement never registers invisible controls");
    }

    private static final class Capture implements AIScriptTaskPanel.Renderer {
        final List<String> text = new ArrayList<>();
        final Map<String, Runnable> buttons = new LinkedHashMap<>();
        final Map<String, Consumer<String>> fields = new LinkedHashMap<>();
        public float paragraph(String value, float x, float y, float width, int size, boolean warning, boolean draw) { text.add(value); return y + 20; }
        public void button(String id, String label, float x, float y, float width, boolean selected, Runnable clicked) { buttons.put(id, clicked); }
        public void field(String id, String label, String value, String hint, float x, float y, float width, int maxLength, Consumer<String> changed) { fields.put(id, changed); }
    }
    private static void rejected(Runnable action, String message) {
        try { action.run(); throw new AssertionError(message); }
        catch (IllegalArgumentException expected) { check(true, message); }
    }
    private static void check(boolean pass, String message) { if (!pass) throw new AssertionError(message); checks++; }
}
