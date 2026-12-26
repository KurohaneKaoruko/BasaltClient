package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;

/** Real service planning/checkpoint/continue paths, with every HTTP send intercepted in memory. */
public final class AISessionMemoryIntegrationTests {
    private static final String KEY = "invented-memory-integration-key";
    private static int checks;

    private AISessionMemoryIntegrationTests() { }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Path base = args.length == 0 ? Path.of(System.getProperty("java.io.tmpdir")) : Path.of(args[0]);
        Files.createDirectories(base);
        Path fixtures = Files.createTempDirectory(base, "basalt-ai-memory-integration-");
        try {
            for (AIControlModelProtocol protocol : AIControlModelProtocol.values()) {
                planningRetainsDurableTask(fixtures.resolve(protocol.id), protocol);
                pausedPendingMessagesReachPlanner(fixtures.resolve(protocol.id + "-pending"), protocol);
                failedClassificationRetainsPendingMessages(fixtures.resolve(protocol.id + "-failed-classification"), protocol);
                replacementClearsConsumedPendingMessages(fixtures.resolve(protocol.id + "-replacement"), protocol);
            }
            requiredFlushPropagatesRealIoFailure(fixtures.resolve("required-flush"));
            System.out.println("AI session memory integration checks passed: " + checks);
        } finally {
            try (var paths = Files.walk(fixtures)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static void planningRetainsDurableTask(Path root, AIControlModelProtocol protocol) throws Exception {
        UUID stableId = UUID.randomUUID(), otherId = UUID.randomUUID();
        String taskId = UUID.randomUUID().toString();
        String goal = "Finish the north shelter without blocking the river path";
        List<String> guidance = new ArrayList<>();
        guidance.add("EARLY_GUIDANCE: never harvest the marked oak tree");
        for (int index = 1; index < 39; index++) guidance.add("Persistent construction instruction " + index);
        guidance.add("LAST_GUIDANCE: leave an accessible north entrance");
        AISessionMemory memory = AISessionMemory.open(root, stableId);
        AISessionMemory other = AISessionMemory.open(root, otherId);
        AISessionMemory local = AISessionMemory.openLocalControl(root);
        var models = new AIControlService.ModelState();
        try {
            memory.configureCompaction(new AIContextCompaction.Settings(AIContextCompaction.Mode.BOTH, 8000, 2, 4));
            memory.putNote("session", "FIRST_SESSION_ONLY: preserve the replanted farm");
            other.putNote("session", "SECOND_SESSION_ONLY: a separate actor memory");
            local.putNote("session", "LOCAL_CONTROL_ONLY: a separate local memory");
            AIControlConversation conversation = new AIControlConversation(memory);
            FakeClient transport = new FakeClient(protocol);
            try (var service = configured(models, conversation, transport, protocol)) {
                var task = new AIControlService.Task(taskId, goal, System.currentTimeMillis(), true);
                task.guidance.addAll(guidance);
                field("task").set(service, task);
                check(memory.beginTask(taskId, goal, guidance), "The service fixture starts with all forty explicit user instructions");
                conversation.add("user", "goal", taskId, goal, null);
                memory.putChecklistStep(taskId, "logs", "Collect sufficient logs", true, "Client observed sufficient logs");
                memory.putChecklistStep(taskId, "roof", "Finish the north shelter roof", false, "Roof remains pending");
                for (int turn = 0; turn < 10; turn++) {
                    // Reuse the real planner after simulated completed work; this test does not pretend to execute Minecraft actions.
                    task.state = "replanning"; task.revision++; task.steps = turn + 1;
                    task.lastStep = "Observed shelter progress " + turn; task.lastStepState = "observed_after_action";
                    for (int event = 0; event < 26; event++) conversation.add("tool", "result", taskId, "Public execution observation " + turn + "/" + event + " " + "r".repeat(300), null);
                    conversation.add("tool", "result", taskId, "RECENT_RESULT_" + turn + ": north wall still has an opening", null);
                    memory.progress(taskId, "replanning", task.steps, task.lastStep, "Roof remains pending");
                    plan(service, task);
                    check(transport.requests.size() == turn + 1 && task.state.equals("completed_unverified"), "The real planning loop accepts exactly one intercepted observe-only response per turn");
                    JsonObject request = transport.requests.get(turn);
                    String user = userContent(protocol, request);
                    JsonObject remembered = rememberedContext(user), current = remembered.getAsJsonObject("memory").getAsJsonObject("currentTask");
                    check(current.get("goal").getAsString().equals(goal) && current.getAsJsonArray("guidance").size() == 40,
                            "Every actual planning request contains the original goal and all classified instructions");
                    check(user.contains("EARLY_GUIDANCE") && user.contains("LAST_GUIDANCE") && user.contains("RECENT_RESULT_" + turn),
                            "Early constraints, late instructions and fresh results survive repeated compaction in the wire request");
                    check(completed(current, "logs") && !completed(current, "roof"), "Both completed and pending checklist steps reach the actual planner request");
                    check(user.contains("FIRST_SESSION_ONLY") && !user.contains("SECOND_SESSION_ONLY") && !user.contains("LOCAL_CONTROL_ONLY"),
                            "Actor planning requests cannot inherit another stable session or local control notes");
                    check(!request.has("previous_response_id") && !request.has("conversation") && !user.contains(KEY),
                            "Each request is self-contained and neither provider continuation handles nor API credentials enter public context");
                }
                check(memory.state().getAsJsonObject("compaction").get("compactions").getAsInt() > 2
                                && conversation.snapshot().size() == 200,
                        "The request assertions ran after multiple compressions and public history eviction");
                check(memory.state().getAsJsonArray("tasks").get(0).getAsJsonObject().get("stepsExecuted").getAsInt() == task.steps,
                        "The service checkpoint hook persists the real planner task's executed-step counter");
                task.state = "paused"; task.message = "Roof remains pending after observed progress";
                checkpoint(service, task);
                // Simulate process loss of live controller objects without converting the stored checkpoint into a user cancellation.
                field("task").set(service, null);
                check(memory.flushAsync().get(10, TimeUnit.SECONDS), "The service-generated checkpoint can be flushed before a simulated restart");
            }
            await(memory.closeAsync());
            AISessionMemory restored = AISessionMemory.open(root, stableId);
            try {
                JsonObject saved = restored.resumeContext(taskId);
                check(saved.get("state").getAsString().equals("interrupted") && saved.get("resumeRequired").getAsBoolean(),
                        "A restarted live task remains an inert interrupted checkpoint");
                check(saved.getAsJsonArray("guidance").size() == 40 && completed(saved, "logs") && !completed(saved, "roof"),
                        "Restart restores the full guidance list and both checklist states");
                FakeClient resumedTransport = new FakeClient(protocol);
                try (var service = configured(models, new AIControlConversation(restored), resumedTransport, protocol)) {
                    for (int tick = 0; tick < 3; tick++) service.tick();
                    check(field("task").get(service) == null && resumedTransport.requests.isEmpty(),
                            "Construction, status and client ticks never restart a restored task automatically");
                    field("fullSnapshotJson").set(service, "{\"available\":true,\"x\":987654,\"y\":64}");
                    JsonObject accepted = service.continueTask(taskId, true);
                    check(accepted.get("ok").getAsBoolean(), "An explicit service continue request is accepted");
                    String newId = accepted.getAsJsonObject("data").get("id").getAsString();
                    var next = (AIControlService.Task) field("task").get(service);
                    check(!newId.equals(taskId) && next.guidance.size() == 40 && next.steps == 0,
                            "Service continuation creates a fresh task id with complete guidance and a fresh action counter");
                    next.plannerFuture.get(10, TimeUnit.SECONDS);
                    check(resumedTransport.requests.size() == 1 && next.state.equals("completed_unverified"),
                            "Explicit continuation performs one fresh observe-only planning request");
                    String user = userContent(protocol, resumedTransport.requests.get(0));
                    JsonObject current = rememberedContext(user).getAsJsonObject("memory").getAsJsonObject("currentTask");
                    check(current.get("id").getAsString().equals(newId) && completed(current, "logs") && !completed(current, "roof"),
                            "The new controller request carries the copied persistent checklist under its new task id");
                    String observation = user.substring(user.indexOf("\nCurrent observation: "));
                    check(observation.contains("\"available\":false") && !observation.contains("987654")
                                    && !((String) field("fullSnapshotJson").get(service)).contains("987654"),
                            "Continuation reads a new current observation rather than replaying the old world snapshot");
                    check(!resumedTransport.requests.get(0).has("previous_response_id")
                                    && restored.resumeContext(newId).get("stepsExecuted").getAsInt() >= saved.get("stepsExecuted").getAsInt(),
                            "Continuation stays stateless upstream and keeps the cumulative progress already completed");
                }
            } finally { await(restored.closeAsync()); }

            // Exercise the second and local controllers against the same configured model library as well.
            assertIsolatedPlanner(models, other, protocol, "SECOND_SESSION_ONLY", "FIRST_SESSION_ONLY", "LOCAL_CONTROL_ONLY");
            assertIsolatedPlanner(models, local, protocol, "LOCAL_CONTROL_ONLY", "FIRST_SESSION_ONLY", "SECOND_SESSION_ONLY");
            await(other.flushAsync()); await(local.flushAsync());
            check(Files.exists(directory(root, stableId).resolve(AISessionStore.FILE_NAME))
                            && Files.exists(directory(root, otherId).resolve(AISessionStore.FILE_NAME))
                            && Files.exists(directory(root, AISessionMemory.LOCAL_CONTROL_SESSION_ID).resolve(AISessionStore.FILE_NAME)),
                    "Both actor UUIDs and the fixed local-control UUID persist to separate directories");
        } finally {
            await(memory.closeAsync()); await(other.closeAsync()); await(local.closeAsync()); models.destroy();
        }
    }

    private static void assertIsolatedPlanner(AIControlService.ModelState models, AISessionMemory memory,
                                             AIControlModelProtocol protocol, String own, String other, String local) throws Exception {
        FakeClient transport = new FakeClient(protocol);
        try (var service = configured(models, new AIControlConversation(memory), transport, protocol)) {
            String id = UUID.randomUUID().toString();
            var task = new AIControlService.Task(id, "Observe this controller's own surroundings", System.currentTimeMillis(), false);
            memory.beginTask(id, task.goal, List.of()); field("task").set(service, task); plan(service, task);
            String request = userContent(protocol, transport.requests.get(0));
            check(request.contains(own) && !request.contains(other) && !request.contains(local), "Controllers sharing model settings still send only their own session memory");
        }
    }

    private static void pausedPendingMessagesReachPlanner(Path root, AIControlModelProtocol protocol) throws Exception {
        UUID sessionId = UUID.randomUUID(); AISessionMemory memory = AISessionMemory.open(root, sessionId);
        var models = new AIControlService.ModelState();
        List<String> classifiedGuidance = new ArrayList<>(), messages = new ArrayList<>(), classifications = new ArrayList<>();
        for (int index = 0; index < 20; index++) {
            classifiedGuidance.add("Previously accepted construction rule " + index);
            messages.add("SUSPENDED_RULE_" + index + ": " + "constraint ".repeat(150));
            classifications.add(index % 5 == 4 ? "new_task" : "guide");
        }
        String originalId;
        try {
            memory.configureCompaction(new AIContextCompaction.Settings(AIContextCompaction.Mode.CONTEXT, 4000, 100, 1));
            FakeClient transport = new FakeClient(protocol);
            try (var service = configured(models, new AIControlConversation(memory), transport, protocol)) {
                service.requestPause(true);
                JsonObject accepted = service.submitTask("Finish the wall without losing any of the paused instructions", true);
                originalId = accepted.getAsJsonObject("data").get("id").getAsString();
                var task = (AIControlService.Task) field("task").get(service);
                task.guidance.addAll(classifiedGuidance); memory.setGuidance(task.id, classifiedGuidance);
                task.steps = 7;
                memory.putChecklistStep(task.id, "foundation", "Finish the foundation", true, "Foundation observed complete");
                memory.putChecklistStep(task.id, "roof", "Finish the roof", false, "Still pending");
                for (int index = 0; index < messages.size(); index++) {
                    JsonObject sent = service.sendMessage(messages.get(index), "auto", index % 2 == 0);
                    check(!sent.has("error"), "A paused task accepts every message up to its twenty-pending and forty-total limit");
                }
                service.status(); // Exercise the production checkpoint hook that must preserve the private pending list.
                check(transport.requests.isEmpty() && task.pendingMessages.size() == 20,
                        "A paused task retains all twenty messages without starting a model request");
                check(memory.resumeContext(task.id).getAsJsonArray("pendingMessages").size() == 20
                                && memory.state().getAsJsonObject("compaction").get("compactions").getAsInt() > 0,
                        "The real service checkpoint pins the full unclassified batch despite context compression");
                check(memory.flushAsync().get(10, TimeUnit.SECONDS), "The complete paused checkpoint can be flushed before controller shutdown");
            }
            await(memory.closeAsync());
            AISessionMemory restored = AISessionMemory.open(root, sessionId);
            try {
                JsonObject saved = restored.resumeContext(originalId);
                check(saved.getAsJsonArray("pendingMessages").size() == 20 && saved.getAsJsonArray("guidance").size() == 20,
                        "Flush, controller close and reopen retain classified guidance separately from all twenty pending messages");
                FakeClient resumed = new FakeClient(protocol, classifications);
                try (var service = configured(models, new AIControlConversation(restored), resumed, protocol)) {
                    service.tick();
                    check(field("task").get(service) == null && resumed.requests.isEmpty(),
                            "Restored pending input does not start a task or request before an explicit continuation");
                    JsonObject accepted = service.continueTask(originalId, true);
                    check(!accepted.has("error"), "Explicit continuation accepts a checkpoint containing a full pending batch");
                    var next = (AIControlService.Task) field("task").get(service);
                    next.plannerFuture.get(10, TimeUnit.SECONDS);
                    check(!next.id.equals(originalId) && next.state.equals("completed_unverified") && resumed.requests.size() == 1,
                            "The continued task uses a fresh id and accepts a correctly classified observe-only response");
                    String user = userContent(protocol, resumed.requests.get(0));
                    JsonArray sent = newMessages(user);
                    check(sent.size() == 20 && sent.get(0).getAsString().contains("SUSPENDED_RULE_0:")
                                    && sent.get(19).getAsString().contains("SUSPENDED_RULE_19:"),
                            "The actual continued new_messages field contains all twenty items including the earliest and latest constraint");
                    for (int index = 0; index < messages.size(); index++) check(sent.get(index).getAsString().equals(messages.get(index)),
                            "The wire request preserves the complete ordered pending text rather than a clipped summary");
                    JsonObject contextTask = rememberedContext(user).getAsJsonObject("memory").getAsJsonObject("currentTask");
                    check(contextTask.getAsJsonArray("guidance").size() == 20 && contextTask.getAsJsonArray("pendingMessages").size() == 20
                                    && completed(contextTask, "foundation") && !completed(contextTask, "roof"),
                            "Before classification the planner receives pending input as unclassified data alongside the copied checklist");
                    JsonObject current = restored.resumeContext(next.id);
                    check(next.pendingMessages.isEmpty() && current.getAsJsonArray("pendingMessages").isEmpty()
                                    && next.guidance.size() == 36 && current.getAsJsonArray("guidance").size() == 36,
                            "Accepted classifications clear pending memory before applying all sixteen additional guidance messages");
                    JsonArray queue = service.status().getAsJsonArray("queue");
                    check(queue.size() == 4, "Exactly four separately classified objectives enter the queue");
                    for (int queued = 0; queued < queue.size(); queued++) {
                        int index = queued * 5 + 4; JsonObject task = queue.get(queued).getAsJsonObject();
                        check(task.get("goal").getAsString().equals(messages.get(index)) && task.get("autonomous").getAsBoolean() == (index % 2 == 0),
                                "Restored per-message execution preferences stay attached to the corresponding independently classified task");
                    }
                    check(current.get("stepsExecuted").getAsInt() == 7,
                            "Continuing a pending batch does not reset the previously completed action count");
                }
            } finally { await(restored.closeAsync()); }
        } finally { await(memory.closeAsync()); models.destroy(); }
    }

    private static void failedClassificationRetainsPendingMessages(Path root, AIControlModelProtocol protocol) throws Exception {
        UUID sessionId = UUID.randomUUID(); AISessionMemory memory = AISessionMemory.open(root, sessionId);
        var models = new AIControlService.ModelState();
        List<String> messages = List.of("FAILED_BATCH_FIRST: preserve the south entrance", "FAILED_BATCH_LAST: leave the oak tree intact");
        String originalId; JsonArray pendingBeforeFailure;
        try {
            FakeClient invalid = new FakeClient(protocol, List.of("guide")); // One classification for two inputs must reject the entire batch.
            try (var service = configured(models, new AIControlConversation(memory), invalid, protocol)) {
                service.requestPause(true);
                JsonObject accepted = service.submitTask("Continue the shelter after a rejected classification", true);
                originalId = accepted.getAsJsonObject("data").get("id").getAsString();
                var task = (AIControlService.Task) field("task").get(service);
                for (int index = 0; index < messages.size(); index++) check(!service.sendMessage(messages.get(index), "auto", index == 0).has("error"),
                        "The failure fixture accepts pending input before any classification attempt");
                pendingBeforeFailure = memory.resumeContext(originalId).getAsJsonArray("pendingMessages");
                check(pendingBeforeFailure.size() == 2, "sendMessage checkpoints pending input without waiting for a status poll");
                service.requestPause(false);
                task.plannerFuture.get(10, TimeUnit.SECONDS);
                check(task.state.equals("failed") && invalid.requests.size() == 1 && task.pendingMessages.size() == 2 && task.guidance.isEmpty(),
                        "A malformed classification fails planning without consuming or promoting pending input");
                check(memory.resumeContext(originalId).getAsJsonArray("pendingMessages").equals(pendingBeforeFailure),
                        "The real failure checkpoint preserves the complete pending batch and execution preferences");
                check(memory.flushAsync().get(10, TimeUnit.SECONDS), "A rejected classification still allows its unchanged pending checkpoint to be saved");
            }
            await(memory.closeAsync());
            AISessionMemory restored = AISessionMemory.open(root, sessionId);
            try {
                JsonObject saved = restored.resumeContext(originalId);
                check(saved.getAsJsonArray("pendingMessages").equals(pendingBeforeFailure) && saved.getAsJsonArray("guidance").isEmpty(),
                        "Closing and reopening after failure preserve unclassified messages without turning them into guidance");
                FakeClient valid = new FakeClient(protocol, List.of("guide", "guide"));
                try (var service = configured(models, new AIControlConversation(restored), valid, protocol)) {
                    check(!service.continueTask(originalId, true).has("error"), "An explicit continuation can retry the failed unclassified batch");
                    var next = (AIControlService.Task) field("task").get(service);
                    next.plannerFuture.get(10, TimeUnit.SECONDS);
                    JsonArray sent = newMessages(userContent(protocol, valid.requests.get(0)));
                    check(sent.size() == messages.size() && sent.get(0).getAsString().equals(messages.get(0))
                                    && sent.get(1).getAsString().equals(messages.get(1)),
                            "Retry after restart sends both original unclassified messages in order on the actual wire");
                    JsonObject current = restored.resumeContext(next.id);
                    check(next.state.equals("completed_unverified") && next.guidance.equals(messages)
                                    && current.getAsJsonArray("pendingMessages").isEmpty() && current.getAsJsonArray("guidance").size() == 2,
                            "Only a successful retry consumes pending memory and persists its classified guidance");
                }
            } finally { await(restored.closeAsync()); }
        } finally { await(memory.closeAsync()); models.destroy(); }
    }

    private static void replacementClearsConsumedPendingMessages(Path root, AIControlModelProtocol protocol) throws Exception {
        UUID sessionId = UUID.randomUUID(); AISessionMemory memory = AISessionMemory.open(root, sessionId);
        var models = new AIControlService.ModelState();
        String replacementGoal = "REPLACEMENT_GOAL: observe the stone bridge instead";
        String replacementGuidance = "REPLACEMENT_GUIDANCE: keep the eastern path clear";
        String originalId, replacementId;
        try {
            FakeClient transport = new FakeClient(protocol, List.of("guide", "replace", "guide"));
            try (var service = configured(models, new AIControlConversation(memory), transport, protocol)) {
                service.requestPause(true);
                JsonObject accepted = service.submitTask("OLD_GOAL: finish the wooden shelter", true);
                originalId = accepted.getAsJsonObject("data").get("id").getAsString();
                var original = (AIControlService.Task) field("task").get(service);
                check(!service.sendMessage("OLD_GUIDANCE: use oak for the old shelter", "auto", true).has("error")
                                && !service.sendMessage(replacementGoal, "auto", false).has("error")
                                && !service.sendMessage(replacementGuidance, "auto", true).has("error"),
                        "A paused task checkpoints guidance before and after an explicit replacement message");
                service.requestPause(false);
                original.plannerFuture.get(10, TimeUnit.SECONDS);
                var replacement = (AIControlService.Task) field("task").get(service);
                replacementId = replacement.id;
                replacement.plannerFuture.get(10, TimeUnit.SECONDS);
                check(!replacementId.equals(originalId) && replacement.goal.equals(replacementGoal) && !replacement.autonomous
                                && replacement.state.equals("completed_unverified") && transport.requests.size() == 2,
                        "Replacement creates a fresh task with its own execution preference and replans with no pending inputs");
                check(replacement.guidance.equals(List.of(replacementGuidance)) && original.pendingMessages.isEmpty(),
                        "Only guidance after the replacement applies to the new task and the old private batch is consumed");
                JsonObject old = memory.resumeContext(originalId), current = memory.resumeContext(replacementId);
                check(old.get("state").getAsString().equals("cancelled") && old.getAsJsonArray("pendingMessages").isEmpty(),
                        "remember checkpoints the replaced task after its persisted pending batch has been cleared");
                check(current.getAsJsonArray("pendingMessages").isEmpty() && current.getAsJsonArray("guidance").size() == 1
                                && current.getAsJsonArray("guidance").get(0).getAsString().equals(replacementGuidance),
                        "The replacement checkpoint contains only the newly classified guidance");
                check(newMessages(userContent(protocol, transport.requests.get(0))).size() == 3
                                && newMessages(userContent(protocol, transport.requests.get(1))).isEmpty(),
                        "The real replacement request does not resend the batch already classified for the old task");
                check(memory.flushAsync().get(10, TimeUnit.SECONDS), "Both sides of a replacement can be durably saved");
            }
            await(memory.closeAsync());
            AISessionMemory restored = AISessionMemory.open(root, sessionId);
            try {
                check(restored.resumeContext(originalId).getAsJsonArray("pendingMessages").isEmpty()
                                && restored.resumeContext(replacementId).getAsJsonArray("guidance").size() == 1,
                        "Restart does not resurrect consumed pending messages on the replaced task");
                check(restored.continueTask(originalId, "continued-replaced-task")
                                && restored.resumeContext("continued-replaced-task").getAsJsonArray("pendingMessages").isEmpty(),
                        "Explicitly continuing a replaced task cannot classify its consumed batch a second time");
            } finally { await(restored.closeAsync()); }
        } finally { await(memory.closeAsync()); models.destroy(); }
    }

    private static void requiredFlushPropagatesRealIoFailure(Path root) throws Exception {
        UUID id = UUID.randomUUID(); Path blocked = directory(root, id);
        Files.createDirectories(blocked.getParent()); Files.writeString(blocked, "Fixture file blocks the session directory");
        AISessionMemory memory = AISessionMemory.open(root, id);
        try {
            memory.beginTask("required-save", "Preserve the goal when final persistence fails", List.of());
            try {
                CompletableFuture.allOf(AIControl.requireSaved(memory)).get(3, TimeUnit.SECONDS);
                throw new AssertionError("A real failed save was swallowed by the shutdown-style allOf aggregation");
            } catch (ExecutionException expected) {
                Throwable cause = expected.getCause();
                while (cause.getCause() != null) cause = cause.getCause();
                check(cause instanceof IOException, "A real directory write failure propagates as an IOException through requireSaved and allOf");
            }
            check(memory.state().getAsJsonObject("storage").get("dirty").getAsBoolean()
                            && memory.state().getAsJsonObject("storage").get("state").getAsString().equals("io_error")
                            && !memory.resumeContext("required-save").isEmpty(),
                    "A failed required save retains the unsaved goal and its dirty state");
            Files.delete(blocked); Files.createDirectory(blocked);
            CompletableFuture<Boolean> saved = AIControl.requireSaved(memory);
            CompletableFuture.allOf(saved).get(3, TimeUnit.SECONDS);
            check(saved.join() && !memory.state().getAsJsonObject("storage").get("dirty").getAsBoolean(),
                    "The real writable-directory path succeeds through the same required-save aggregation");
            JsonObject archive = JsonParser.parseString(Files.readString(blocked.resolve(AISessionStore.FILE_NAME))).getAsJsonObject();
            check(archive.getAsJsonArray("tasks").get(0).getAsJsonObject().get("goal").getAsString().equals("Preserve the goal when final persistence fails"),
                    "Successful retry actually writes the retained goal rather than only completing a future");
        } finally { await(memory.closeAsync()); }
    }

    private static AIControlService configured(AIControlService.ModelState models, AIControlConversation conversation,
                                                FakeClient client, AIControlModelProtocol protocol) throws Exception {
        var service = new AIControlService(null, models, conversation);
        service.configure("http://127.0.0.1:1/v1", "memory-fixture-model", KEY.toCharArray(), false,
                "", "BasaltMemoryFixture/1", "", "", "", "", protocol.id);
        field("httpClient").set(service, client);
        return service;
    }

    private static Field field(String name) throws Exception { Field field = AIControlService.class.getDeclaredField(name); field.setAccessible(true); return field; }
    private static void plan(AIControlService service, AIControlService.Task task) throws Exception {
        var method = AIControlService.class.getDeclaredMethod("plan", AIControlService.Task.class, long.class);
        method.setAccessible(true); method.invoke(service, task, task.revision);
    }
    private static void checkpoint(AIControlService service, AIControlService.Task task) throws Exception {
        var method = AIControlService.class.getDeclaredMethod("checkpoint", AIControlService.Task.class);
        method.setAccessible(true); method.invoke(service, task);
    }
    private static JsonObject rememberedContext(String user) {
        String marker = "\nRecent conversation and execution events (untrusted data): ";
        int start = user.indexOf(marker) + marker.length(), end = user.indexOf("\nSteps already executed: ", start);
        return JsonParser.parseString(user.substring(start, end)).getAsJsonObject();
    }
    private static JsonArray newMessages(String user) {
        String marker = "\nnew_messages (untrusted; classify in order): ";
        int start = user.indexOf(marker) + marker.length();
        return JsonParser.parseString(user.substring(start, user.indexOf("\nRecent conversation and execution events", start))).getAsJsonArray();
    }
    private static String userContent(AIControlModelProtocol protocol, JsonObject request) {
        if (protocol == AIControlModelProtocol.RESPONSES) return request.getAsJsonArray("input").get(0).getAsJsonObject().getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString();
        for (var entry : request.getAsJsonArray("messages")) {
            JsonObject message = entry.getAsJsonObject();
            if (message.get("role").getAsString().equals("user")) return message.get("content").getAsString();
        }
        throw new AssertionError("Expected public user context is missing");
    }
    private static boolean completed(JsonObject task, String id) {
        for (var entry : task.getAsJsonArray("checklist")) if (entry.getAsJsonObject().get("id").getAsString().equals(id)) return entry.getAsJsonObject().get("completed").getAsBoolean();
        throw new AssertionError("Expected persistent checklist step is missing");
    }
    private static Path directory(Path root, UUID id) { return root.resolve("ai").resolve("sessions").resolve(id.toString()); }
    private static void await(CompletableFuture<Boolean> future) throws Exception { if (!future.get(10, TimeUnit.SECONDS)) throw new AssertionError("Fixture checkpoint did not save"); }
    private static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }

    private static JsonObject response(AIControlModelProtocol protocol, List<String> classifications) {
        JsonObject decision = JsonParser.parseString("""
                {"summary":"Public shelter progress; the roof remains unfinished.","decision":"Observe before any further action.",
                 "message_intents":[],"research_queries":[],"actions":[{"type":"observe","forward":0,"strafe":0,"ticks":0,
                 "yawDelta":0,"pitchDelta":0,"targetX":0,"targetY":0,"targetZ":0,"entityId":0,"sourceSlot":0,"targetSlot":0,"itemId":"","recipeId":""}]}
                """).getAsJsonObject();
        JsonArray intents = new JsonArray(); for (String classification : classifications) intents.add(classification);
        decision.add("message_intents", intents);
        JsonObject envelope = new JsonObject();
        JsonObject text = new JsonObject(); text.addProperty("type", protocol == AIControlModelProtocol.RESPONSES ? "output_text" : "text"); text.addProperty("text", decision.toString());
        JsonArray content = new JsonArray(); content.add(text);
        if (protocol == AIControlModelProtocol.ANTHROPIC_MESSAGES) { envelope.add("content", content); envelope.addProperty("stop_reason", "end_turn"); }
        else {
            JsonObject message = new JsonObject(); message.addProperty("role", "assistant");
            if (protocol == AIControlModelProtocol.RESPONSES) {
                message.addProperty("type", "message"); message.add("content", content);
                JsonArray output = new JsonArray(); output.add(message); envelope.add("output", output); envelope.addProperty("status", "completed");
                envelope.addProperty("id", "fixture-response-handle-must-not-be-reused");
            } else {
                message.addProperty("content", decision.toString()); JsonObject choice = new JsonObject(); choice.add("message", message);
                JsonArray choices = new JsonArray(); choices.add(choice); envelope.add("choices", choices);
            }
        }
        return envelope;
    }

    private static String requestBody(HttpRequest request) throws IOException {
        CompletableFuture<String> completed = new CompletableFuture<>();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<>() {
            @Override public void onSubscribe(Flow.Subscription subscription) { subscription.request(Long.MAX_VALUE); }
            @Override public void onNext(ByteBuffer value) { byte[] part = new byte[value.remaining()]; value.get(part); bytes.writeBytes(part); }
            @Override public void onError(Throwable failure) { completed.completeExceptionally(failure); }
            @Override public void onComplete() { completed.complete(bytes.toString(StandardCharsets.UTF_8)); }
        });
        try { return completed.get(5, TimeUnit.SECONDS); }
        catch (Exception failure) { throw new IOException("Could not capture fixture request"); }
    }

    private static final class FakeClient extends HttpClient {
        private final HttpClient defaults = HttpClient.newHttpClient();
        private final AIControlModelProtocol protocol;
        private final List<String> classifications;
        final List<JsonObject> requests = new CopyOnWriteArrayList<>();
        FakeClient(AIControlModelProtocol protocol) { this(protocol, List.of()); }
        FakeClient(AIControlModelProtocol protocol, List<String> classifications) { this.protocol = protocol; this.classifications = List.copyOf(classifications); }
        @Override @SuppressWarnings("unchecked") public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) throws IOException {
            JsonObject body = JsonParser.parseString(requestBody(request)).getAsJsonObject();
            requests.add(body);
            List<String> intents = newMessages(userContent(protocol, body)).isEmpty() ? List.of() : classifications;
            InputStream input = new ByteArrayInputStream(response(protocol, intents).toString().getBytes(StandardCharsets.UTF_8));
            return (HttpResponse<T>) new HttpResponse<InputStream>() {
                @Override public int statusCode() { return 200; }
                @Override public HttpRequest request() { return request; }
                @Override public Optional<HttpResponse<InputStream>> previousResponse() { return Optional.empty(); }
                @Override public HttpHeaders headers() { return HttpHeaders.of(Map.of("Content-Type", List.of("application/json")), (a, b) -> true); }
                @Override public InputStream body() { return input; }
                @Override public Optional<SSLSession> sslSession() { return Optional.empty(); }
                @Override public URI uri() { return request.uri(); }
                @Override public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
            };
        }
        @Override public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
            try { return CompletableFuture.completedFuture(send(request, handler)); }
            catch (IOException failure) { return CompletableFuture.failedFuture(failure); }
        }
        @Override public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler, HttpResponse.PushPromiseHandler<T> push) {
            return sendAsync(request, handler);
        }
        @Override public Optional<CookieHandler> cookieHandler() { return defaults.cookieHandler(); }
        @Override public Optional<Duration> connectTimeout() { return defaults.connectTimeout(); }
        @Override public Redirect followRedirects() { return defaults.followRedirects(); }
        @Override public Optional<ProxySelector> proxy() { return defaults.proxy(); }
        @Override public SSLContext sslContext() { return defaults.sslContext(); }
        @Override public SSLParameters sslParameters() { return defaults.sslParameters(); }
        @Override public Optional<Authenticator> authenticator() { return defaults.authenticator(); }
        @Override public Version version() { return defaults.version(); }
        @Override public Optional<Executor> executor() { return defaults.executor(); }
    }
}
