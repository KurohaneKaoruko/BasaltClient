package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import mc.basalt.client.system.config.AICredentialStore;
import mc.basalt.client.system.modules.Modules;
import net.minecraft.client.KeyMapping;

import java.lang.reflect.Field;
import java.net.http.HttpRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/** Isolated lifecycle/persistence checks, using only invented credentials and temporary files. */
public final class AIControlLifecycleTests {
    private static int checks;
    private static final String FAKE_KEY = "invented-lifecycle-credential";

    private AIControlLifecycleTests() { }

    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("basalt-ai-lifecycle-");
        try {
            sessionLifetime(directory.resolve("session"));
            credentialMutations(directory.resolve("mutations"));
            malformedRecords(directory.resolve("import"));
            damagedCredentials(directory.resolve("damaged"));
            gameAccessScopePersistence();
            pauseHandoff();
        } finally {
            try (var files = Files.walk(directory)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
            }
        }
        System.out.println("AIControl lifecycle checks passed: " + checks);
    }

    private static void sessionLifetime(Path directory) throws Exception {
        Path credentialFile = directory.resolve("ai-credentials.json");
        AtomicInteger saves = new AtomicInteger();
        var state = new AIControlService.ModelState(new AICredentialStore(credentialFile), saves::incrementAndGet);
        var first = new AIControlService(null, state);
        String selected = "";
        for (AIControlModelProtocol protocol : AIControlModelProtocol.values()) {
            selected = configure(first, "", protocol.id, FAKE_KEY, false).get("activeModelId").getAsString();
        }
        String firstId = first.status().getAsJsonArray("models").get(0).getAsJsonObject().get("id").getAsString();
        first.selectModel(firstId);
        JsonObject expected = first.status();
        first.requestPause(true);
        first.submitTask("old task must never resume", true);
        first.submitTask("old queued task must never resume", true);
        char[] retainedKey = selectedKey(first);
        first.close();
        check(!allZero(retainedKey), "Disabling a module service retains the session credential");
        check(!first.removeModel(firstId).get("ok").getAsBoolean(), "An old closed HTTP service cannot mutate retained models");
        char[] staleRequestKey = "invented-stale-key".toCharArray();
        check(!first.configure("https://example.invalid/v1", "stale", staleRequestKey, false,
                "", "BasaltTest", "", "", "", "").get("ok").getAsBoolean() && allZero(staleRequestKey),
                "A late configuration request fails closed and erases its request key");

        for (int cycle = 0; cycle < 3; cycle++) {
            try (var next = new AIControlService(null, state)) {
                JsonObject status = next.status();
                check(status.getAsJsonArray("models").equals(expected.getAsJsonArray("models"))
                                && firstId.equals(status.get("activeModelId").getAsString()),
                        "All model metadata, names, IDs, protocols and active selection survive module toggles");
                check(status.get("task").isJsonNull() && status.getAsJsonArray("queue").isEmpty()
                                && status.getAsJsonArray("history").isEmpty() && status.getAsJsonArray("conversation").isEmpty()
                                && status.getAsJsonObject("snapshot").isEmpty() && !next.isPaused(),
                        "A fresh service has no old tasks, observations, queue or pause state");
                for (var model : status.getAsJsonArray("models")) {
                    JsonObject entry = model.getAsJsonObject();
                    next.selectModel(entry.get("id").getAsString());
                    assertRequestKey(next, FAKE_KEY, entry.get("protocol").getAsString());
                }
                next.selectModel(firstId);
            }
        }
        check(saves.get() >= 4, "Model changes and active selection request immediate metadata saves");
        JsonObject metadata = state.capture();
        Path config = directory.resolve("config.json");
        JsonObject root = new JsonObject();
        root.add("aiControl", metadata);
        Files.writeString(config, root.toString());
        String publicJson = Files.readString(config);
        check(!publicJson.contains(FAKE_KEY) && !publicJson.contains("apiKey") && !publicJson.contains("Authorization")
                        && !publicJson.contains("\"key\"") && !publicJson.contains("configured"),
                "Ordinary configuration contains only allowlisted non-sensitive metadata");
        var module = new AIControl();
        var modelField = AIControl.class.getDeclaredField("modelState");
        modelField.setAccessible(true);
        var integrationState = restore(metadata, credentialFile);
        modelField.set(module, integrationState);
        mc.basalt.client.system.config.AIControlConfigTests.run(directory.resolve("config-integration"), module, FAKE_KEY);
        integrationState.destroy();
        state.clearMemoryKeys();
        check(allZero(retainedKey), "Formal shutdown erases even retained credential arrays");
        var restarted = new AIControlService.ModelState(new AICredentialStore(credentialFile), () -> { });
        restarted.restore(JsonParser.parseString(Files.readString(config)).getAsJsonObject().getAsJsonObject("aiControl"));
        try (var next = new AIControlService(null, restarted)) {
            check(next.status().getAsJsonArray("models").equals(expected.getAsJsonArray("models"))
                            && firstId.equals(next.status().get("activeModelId").getAsString()),
                    "A new game restores all non-secret settings and its selection");
            assertRequestKey(next, FAKE_KEY, "chat_completions");
            check(!next.status().toString().contains(FAKE_KEY) && !next.status().toString().contains("apiKey"),
                    "Restored credentials remain absent from public status");
        }
        restarted.destroy();
        state.destroy();
        var isolated = new AIControlService(null);
        configure(isolated, "", "responses", FAKE_KEY, false);
        char[] isolatedKey = selectedKey(isolated);
        isolated.close();
        check(allZero(isolatedKey) && isolated.status().getAsJsonArray("models").isEmpty(),
                "Standalone null-Minecraft services own and destroy their credentials");
    }

    private static void credentialMutations(Path directory) throws Exception {
        Path file = directory.resolve("ai-credentials.json");
        var state = new AIControlService.ModelState(new AICredentialStore(file), () -> { });
        String id;
        JsonObject metadata;
        try (var service = new AIControlService(null, state)) {
            id = configure(service, "", "responses", FAKE_KEY, false).get("activeModelId").getAsString();
            char[] old = selectedKey(service);
            configure(service, id, "responses", "invented-replacement-key", false);
            check(allZero(old), "Replacing a credential zeroes the superseded array");
            metadata = state.capture();
        }
        var restarted = restore(metadata, file);
        try (var service = new AIControlService(null, restarted)) {
            assertRequestKey(service, "invented-replacement-key", "responses");
            configure(service, id, "responses", "", true);
            check(!service.status().get("configured").getAsBoolean(), "Clearing a credential clears the in-memory state");
        }
        var cleared = restore(metadata, file);
        try (var service = new AIControlService(null, cleared)) {
            check(!service.status().get("configured").getAsBoolean(), "A cleared credential stays empty after game restart");
            configure(service, id, "responses", "", false);
            check(!service.status().get("configured").getAsBoolean(), "Saving an empty key cannot revive a cleared credential");
            configure(service, id, "responses", FAKE_KEY, false);
            check(service.removeModel(id).getAsJsonArray("models").isEmpty(), "Deleting a model removes its session metadata");
        }
        check(JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonObject("keys").isEmpty(),
                "Deleting a model synchronously removes its persisted credential");
        // Even stale metadata cannot revive a deleted credential.
        var stale = restore(metadata, file);
        try (var service = new AIControlService(null, stale)) {
            check(!service.status().get("configured").getAsBoolean(), "Stale metadata never revives a deleted key");
        }
        for (var item : List.of(state, restarted, cleared, stale)) item.destroy();
    }

    private static void malformedRecords(Path directory) throws Exception {
        var original = new AIControlService.ModelState();
        JsonObject good;
        try (var service = new AIControlService(null, original)) {
            configure(service, "", "responses", FAKE_KEY, false);
            good = original.capture().getAsJsonArray("models").get(0).getAsJsonObject().deepCopy();
        }
        JsonObject root = new JsonObject();
        JsonArray records = new JsonArray();
        records.add("bad record");
        for (String field : List.of("endpoint", "model", "name", "id", "protocol", "extraHeaderName", "userAgent")) {
            JsonObject bad = good.deepCopy();
            bad.addProperty("id", UUID.randomUUID().toString());
            bad.addProperty(field, field.equals("endpoint") ? "http://remote.invalid" : "bad\nvalue");
            records.add(bad);
        }
        records.add(good);
        records.add(good.deepCopy());
        JsonObject legacy = good.deepCopy();
        legacy.addProperty("id", UUID.randomUUID().toString());
        for (String field : List.of("protocol", "profile", "userAgent", "xTitle", "httpReferer", "extraHeaderName", "extraHeaderValue")) legacy.remove(field);
        legacy.addProperty("apiKey", FAKE_KEY);
        legacy.addProperty("key", FAKE_KEY);
        legacy.addProperty("Authorization", FAKE_KEY);
        records.add(legacy);
        root.add("models", records);
        root.addProperty("activeModelId", good.get("id").getAsString());
        var state = restore(root, directory.resolve("absent-credentials.json"));
        try (var service = new AIControlService(null, state)) {
            JsonObject status = service.status();
            check(status.getAsJsonArray("models").size() == 2 && "responses".equals(status.get("protocol").getAsString()),
                    "Malformed and duplicate records are skipped individually while valid selected models survive");
            service.selectModel(legacy.get("id").getAsString());
            check("chat_completions".equals(service.status().get("protocol").getAsString())
                            && AIControlService.DEFAULT_USER_AGENT.equals(service.status().get("userAgent").getAsString()),
                    "Missing optional legacy fields use validated defaults");
            check(!service.status().get("configured").getAsBoolean() && !state.capture().toString().contains(FAKE_KEY),
                    "Credentials embedded in ordinary config are ignored and stripped from captures");
        }
        state.restore(new JsonObject());
        state.restore(null);
        check(state.capture().getAsJsonArray("models").size() == 2, "Missing optional model data does not throw or reset existing settings");
        JsonArray many = new JsonArray();
        for (int i = 0; i < 25; i++) {
            JsonObject record = good.deepCopy();
            record.addProperty("id", UUID.randomUUID().toString());
            many.add(record);
        }
        root.add("models", many);
        root.addProperty("activeModelId", "missing");
        state.restore(root);
        check(state.capture().getAsJsonArray("models").size() == 20
                        && state.capture().get("activeModelId").equals(many.get(0).getAsJsonObject().get("id")),
                "Imports enforce the 20-model limit and a valid fallback selection");
        state.destroy();
        original.destroy();
    }

    private static void damagedCredentials(Path directory) throws Exception {
        Path file = directory.resolve("ai-credentials.json");
        Files.createDirectories(directory);
        String damaged = "{\"keys\":";
        Files.writeString(file, damaged);
        var store = new AICredentialStore(file);
        check(store.load().isEmpty(), "Damaged credentials load as empty without affecting model metadata");
        try (var entries = Files.list(directory)) {
            List<Path> backups = entries.filter(path -> path.getFileName().toString().startsWith("ai-credentials.json.broken-")).toList();
            check(backups.size() == 1 && damaged.equals(Files.readString(backups.get(0))),
                    "An unreadable credential file is preserved byte-for-byte before replacement");
        }
        JsonObject keys = new JsonObject();
        keys.addProperty(UUID.randomUUID().toString(), FAKE_KEY);
        check(store.save(keys) && new AICredentialStore(file).load().equals(keys), "A backed-up damaged store can be repaired atomically");
        Path partialFile = directory.resolve("partial-credentials.json");
        JsonObject partialKeys = keys.deepCopy();
        partialKeys.addProperty(UUID.randomUUID().toString(), 123);
        partialKeys.addProperty(UUID.randomUUID().toString(), "invalid\ncredential");
        JsonObject partialRoot = new JsonObject();
        partialRoot.add("keys", partialKeys);
        Files.writeString(partialFile, partialRoot.toString());
        check(new AICredentialStore(partialFile).load().equals(keys), "Malformed credential records do not discard other valid credentials");
        try (var entries = Files.list(directory)) {
            check(entries.anyMatch(path -> path.getFileName().toString().startsWith("partial-credentials.json.broken-")),
                    "Partially damaged credentials are backed up before a later save can replace them");
        }
        Path blocked = directory.resolve("cannot-back-up");
        Files.createDirectory(blocked);
        Files.writeString(blocked.resolve("keep"), "unrelated");
        var unwritable = new AICredentialStore(blocked);
        unwritable.load();
        check(!unwritable.save(keys) && Files.isDirectory(blocked), "A failed credential save never replaces an unrelated directory");
    }

    private static void gameAccessScopePersistence() {
        var state = new AIControlService.ModelState();
        JsonObject limited = new JsonObject();
        limited.addProperty("mode", "limited");
        JsonArray fields = new JsonArray();
        fields.add("player");
        fields.add("entities");
        limited.add("fields", fields);
        JsonObject metadata = new JsonObject();
        metadata.add("gameAccess", limited);
        state.restore(metadata);
        JsonObject capturedLimited = state.capture().getAsJsonObject("gameAccess");
        check("limited".equals(capturedLimited.get("mode").getAsString())
                        && capturedLimited.getAsJsonArray("fields").toString().equals(fields.toString()),
                "A selected limited observation scope round-trips through model metadata");

        JsonObject all = new JsonObject();
        all.addProperty("mode", "all");
        all.add("fields", new JsonArray());
        JsonObject allMetadata = new JsonObject();
        allMetadata.add("gameAccess", all);
        state.restore(allMetadata);
        JsonObject capturedAll = state.capture().getAsJsonObject("gameAccess");
        check("all".equals(capturedAll.get("mode").getAsString())
                        && capturedAll.getAsJsonArray("fields").size() == AIControlGameAccess.FIELDS.size(),
                "All observation scope persists as the fixed bounded field set");

        JsonObject invalid = new JsonObject();
        invalid.addProperty("mode", "limited");
        JsonArray invalidFields = new JsonArray();
        invalidFields.add("not-a-public-field");
        invalid.add("fields", invalidFields);
        JsonObject invalidMetadata = new JsonObject();
        invalidMetadata.add("gameAccess", invalid);
        state.restore(invalidMetadata);
        JsonArray defaultFields = new JsonArray();
        AIControlGameAccess.DEFAULT_FIELDS.forEach(defaultFields::add);
        check(state.capture().getAsJsonObject("gameAccess").get("mode").getAsString().equals("limited")
                        && state.capture().getAsJsonObject("gameAccess").getAsJsonArray("fields").toString()
                        .equals(defaultFields.toString()),
                "Malformed observation scope falls back to the limited default allowlist");
        state.destroy();
    }

    private static void pauseHandoff() throws Exception {
        try (var service = new AIControlService(null)) {
            KeyMapping up = new KeyMapping("ai-test-up", 87, "test");
            KeyMapping down = new KeyMapping("ai-test-down", 83, "test");
            KeyMapping left = new KeyMapping("ai-test-left", 65, "test");
            KeyMapping right = new KeyMapping("ai-test-right", 68, "test");
            Class<?> inputType = Class.forName(AIControlService.class.getName() + "$InputState");
            var constructor = inputType.getDeclaredConstructor(KeyMapping.class, KeyMapping.class, KeyMapping.class, KeyMapping.class);
            constructor.setAccessible(true);
            Object input = constructor.newInstance(up, down, left, right);
            up.setDown(true);
            field("inputState").set(service, input);
            field("movementActive").setBoolean(service, true);
            field("movementTicksLeft").setInt(service, 10);
            field("waitingTicks").setInt(service, 15);
            check(service.isMovementActive(), "Active AI movement is exposed to the sprint-prevention bridge");
            service.requestPause(true);
            check(service.isPaused() && !service.isTakingInput() && !up.isDown()
                            && !field("movementActive").getBoolean(service) && !service.isMovementActive()
                            && field("waitingTicks").getInt(service) == 0,
                    "Pausing releases actual AI movement and waiting state before handing input to the user");
            field("manualControl").setBoolean(service, false);
            field("movementActive").setBoolean(service, true);
            check(service.isPaused() && service.isTakingInput() && service.isMovementActive(),
                    "An active external-control lease exposes its movement while the AI task remains paused");
            field("movementActive").setBoolean(service, false);
            field("manualControl").setBoolean(service, true);
            up.setDown(true);
            service.tick();
            service.requestPause(true);
            service.tick();
            check(up.isDown(), "Paused ticks and repeated pause requests never overwrite human movement");
            check(!AIControlInputPolicy.detachMouse(true, service.isTakingInput(), true)
                            && AIControlInputPolicy.showOverlay(true, true, false),
                    "Manual takeover unblocks mouse buttons, scroll and view while retaining the HUD");
            var task = new AIControlService.Task("paused", "test", System.currentTimeMillis(), true);
            task.state = "paused";
            task.contextReady = true;
            task.actions = List.of(new AIControlService.PlannedAction("move", 1, 0, 10, 0, 0, 0, 0, 0, 0, 0, 0, "", ""));
            task.plannerFuture = new CompletableFuture<>();
            var oldFuture = task.plannerFuture;
            field("task").set(service, task);
            service.requestPause(false);
            check(service.isTakingInput() && !service.isPaused() && oldFuture.isCancelled() && task.actions.isEmpty()
                            && field("inputState").get(service) == null && !field("movementActive").getBoolean(service),
                    "Resuming cancels the old plan and discards old actions before AI reacquires input");
            check(AIControlInputPolicy.detachMouse(true, service.isTakingInput(), true), "Resume restores AI mouse interception");
        }
        check(!AIControlInputPolicy.showOverlay(false, true, false) && !AIControlInputPolicy.showOverlay(true, false, false)
                        && !AIControlInputPolicy.showOverlay(true, true, true), "HUD requires a running module, world and no screen");
        check(AIControlInputPolicy.restoreMouse(true, true, false, true)
                        && !AIControlInputPolicy.restoreMouse(true, true, true, true)
                        && !AIControlInputPolicy.restoreMouse(true, true, false, false)
                        && !AIControlInputPolicy.restoreMouse(false, true, false, true),
                "Mouse restoration requires ownership, focus, a world and no open screen");
        // Shutdown must also find the module after its active service has already been disabled.
        var module = new AIControl();
        var models = new AIControlService.ModelState();
        try (var service = new AIControlService(null, models)) {
            configure(service, "", "responses", FAKE_KEY, false);
            char[] key = selectedKey(service);
            var modelField = AIControl.class.getDeclaredField("modelState");
            modelField.setAccessible(true);
            modelField.set(module, models);
            Modules.get().getAll().add(module);
            try {
                AIControl.shutdownActive();
                check(allZero(key), "Formal shutdown zeroes keys even when the AI module is already disabled");
            } finally {
                Modules.get().getAll().remove(module);
            }
        }
        models.destroy();
    }

    private static AIControlService.ModelState restore(JsonObject metadata, Path credentials) {
        var state = new AIControlService.ModelState(new AICredentialStore(credentials), () -> { });
        state.restore(metadata);
        return state;
    }

    private static JsonObject configure(AIControlService service, String id, String protocol, String key, boolean clear) {
        char[] input = key.toCharArray();
        JsonObject status = service.configureModel(id, "Name " + protocol, "https://example.invalid/v1", "test-model",
                input, clear, "test-profile", "BasaltLifecycleTest/1.0", "Lifecycle title", "https://example.invalid",
                "X-OpenRouter-Title", "allowed value", protocol);
        check(!status.has("ok") && allZero(input), "Validated model saves erase incoming credential arrays");
        return status;
    }

    private static char[] selectedKey(AIControlService service) throws Exception {
        Object config = field("modelConfig").get(service);
        var accessor = config.getClass().getDeclaredMethod("apiKey");
        accessor.setAccessible(true);
        return (char[]) accessor.invoke(config);
    }

    private static void assertRequestKey(AIControlService service, String expected, String protocol) throws Exception {
        Object config = field("modelConfig").get(service);
        var method = AIControlService.class.getDeclaredMethod("modelRequest", config.getClass(), JsonArray.class);
        method.setAccessible(true);
        HttpRequest request = (HttpRequest) method.invoke(null, config, new JsonArray());
        String header = protocol.equals("anthropic_messages") ? "x-api-key" : "Authorization";
        String expectedHeader = protocol.equals("anthropic_messages") ? expected : "Bearer " + expected;
        check(request.timeout().isEmpty() && request.headers().firstValue(header).orElse("").equals(expectedHeader),
                "The restored model supplies its actual credential to the selected protocol request");
    }

    private static Field field(String name) throws Exception {
        Field field = AIControlService.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static boolean allZero(char[] chars) {
        for (char value : chars) if (value != '\0') return false;
        return true;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
