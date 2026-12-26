package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;

import java.util.List;
import java.util.LinkedHashMap;

/** Native configuration and lifecycle checks use the same shared service as the web UI. */
public final class AIWorkspaceTests {
    private static int checks;

    public static void main(String[] args) throws Exception {
        clientPresets();
        AIControl control = new AIControl();
        AIPlayer player = new AIPlayer();
        workspaceOnlyEntries(control, player);
        var shared = control.sharedModels();
        AIWorkspace workspace = new AIWorkspace(control, player);
        try (var running = new AIControlService(null, shared)) {
            String suggested = workspace.status(true).get("nextPlayerName").getAsString();
            player.addSession(suggested, null, 32);
            check(!workspace.status(true).get("nextPlayerName").getAsString().equalsIgnoreCase(suggested),
                    "The next new player does not reuse a name already in the workspace");
            var field = AIControl.class.getDeclaredField("service");
            field.setAccessible(true); field.set(control, running);
            check(workspace.send(true, "test", false, true).has("error"), "Disabled AI player cannot receive native actions");
            check(workspace.send(false, " ", false, true).has("error"), "Empty native messages are rejected before planning");
            check(workspace.send(false, "a".repeat(2001), false, true).has("error"), "Native message limits match the web panel");
            JsonObject model = new JsonObject();
            for (String key : List.of("id", "profile", "xTitle", "httpReferer", "extraHeaderName", "extraHeaderValue")) model.addProperty(key, "");
            model.addProperty("name", "Fixture"); model.addProperty("endpoint", "http://127.0.0.1:1/v1");
            model.addProperty("model", "fixture-model"); model.addProperty("key", "fixture-native-key");
            model.addProperty("userAgent", "BasaltFixture"); model.addProperty("protocol", "chat_completions");
            check(!workspace.saveModel(model).has("error"), "Native model configuration works without enabling a module or opening HTTP");
            String id = running.status().get("activeModelId").getAsString();
            check(running.status().get("configured").getAsBoolean() && workspace.status(true).get("configured").getAsBoolean(),
                    "Native model settings reach both controllers through the shared library");
            check(!workspace.status(true).toString().contains("fixture-native-key"), "Native public status never exposes the saved key");
            check(!workspace.scope("limited", List.of("player")).has("error")
                            && running.gameAccessStatus().getAsJsonObject("scope").getAsJsonArray("fields").size() == 1,
                    "Native context changes reach the running service immediately");
            check(workspace.scope("limited", List.of("unknown")).has("error"), "Native context uses the existing field allowlist");
            workspace.pause(false, true);
            check(running.isPaused(), "Native pause reaches the selected running controller");
            model.addProperty("id", id); model.addProperty("key", "");
            check(!workspace.saveModel(model).has("error") && running.status().get("configured").getAsBoolean(),
                    "An empty edited key retains the saved credential");
            workspace.close();
            check(running.status().get("configured").getAsBoolean() && running.isPaused(),
                    "Closing the GUI preserves the running controller's key and pause state");
            check(control.captureModelConfiguration().getAsJsonArray("models").size() == 1,
                    "Closing the GUI retains model metadata");
        } finally { workspace.close(); shared.destroy(); }
        System.out.println("AI workspace checks passed: " + checks);
    }

    private static void workspaceOnlyEntries(AIControl control, AIPlayer player) {
        Modules registry = new Modules();
        Module ordinary = new Module("WorkspaceListingProbe", "Probe", "Ordinary misc module", Category.Misc) { };
        registry.add(control); registry.add(player); registry.add(ordinary);
        check(registry.getAll().containsAll(List.of(control, player, ordinary)), "AI controllers remain registered for lifecycle handling");
        check(registry.getByName("AIControl") == control && registry.getByName("AIPlayer") == player,
                "The AI workspace can still resolve both controllers by their stable names");
        check(registry.getStored().containsAll(List.of(control, player)), "AI settings remain available to existing persistence");
        check(registry.getByCategory(Category.Misc).equals(List.of(ordinary)), "Misc lists ordinary modules without AI toggles");
        check(registry.getSections().stream().flatMap(section -> section.modules().stream()).toList().equals(List.of(ordinary)),
                "Module overview, search and enabled-only lists cannot expose the workspace controllers");
        check(!control.isEnabled() && !player.isEnabled(), "Listing the AI workspace never starts either controller");
    }

    private static void clientPresets() {
        check(AIClientPresets.all().stream().map(AIClientPresets.Preset::id).toList()
                        .equals(List.of("basalt", "opencode", "codex", "claude-code")),
                "Native model settings expose the same four mainstream client presets");
        for (AIClientPresets.Preset preset : AIClientPresets.all()) {
            var fields = new LinkedHashMap<String, String>();
            fields.put("endpoint", "https://relay.example/v1");
            fields.put("model", "relay-model");
            AIClientPresets.apply(preset, fields);
            check(preset.id().equals(AIClientPresets.detect(fields)), "Preset identity can be detected after application: " + preset.id());
            check("https://relay.example/v1".equals(fields.get("endpoint")) && "relay-model".equals(fields.get("model")),
                    "Applying a client preset leaves the API endpoint and model unchanged: " + preset.id());
            check(fields.get("extraHeaderName").isEmpty() && fields.get("extraHeaderValue").isEmpty(),
                    "Preset selection clears stale optional relay headers: " + preset.id());
        }
        var custom = new LinkedHashMap<String, String>();
        AIClientPresets.apply(AIClientPresets.find("codex"), custom);
        custom.put("userAgent", "CustomAgent/1.0");
        check("custom".equals(AIClientPresets.detect(custom)), "Manual identity edits become a custom preset");
    }

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
}
