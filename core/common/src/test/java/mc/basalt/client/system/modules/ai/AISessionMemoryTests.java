package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Pure JDK/Gson regressions. No Minecraft, HTTP, credentials file, or model endpoint is involved. */
public final class AISessionMemoryTests {
    private static int checks;

    private AISessionMemoryTests() { }

    public static void main(String[] args) throws Exception {
        Path base = args.length == 0 ? Path.of(System.getProperty("java.io.tmpdir")) : Path.of(args[0]);
        Files.createDirectories(base);
        Path fixtures = Files.createTempDirectory(base, "basalt-ai-memory-tests-");
        try {
            publicHistoryPreservesLongTasks();
            compressionModesAndRequestCounting();
            reportedInputThreshold();
            checklistAndMemoryEdits();
            protectedMemoryExceedsSoftTrigger();
            fullGuidanceAndActiveFocus(fixtures.resolve("guidance"));
            pendingMessagesSurviveRestart(fixtures.resolve("pending"));
            legacyArchiveWithoutPendingMessages(fixtures.resolve("legacy"));
            inertRestartAndContinuation(fixtures.resolve("restart"));
            sessionIsolation(fixtures.resolve("isolation"));
            publicOnlyAndCredentialRedaction(fixtures.resolve("redaction"));
            corruptRecoveryAndBounds(fixtures.resolve("recovery"));
            failedWritesAreRetryable(fixtures.resolve("io"));
            coalescedConcurrentCheckpoints(fixtures.resolve("concurrent"));
            maximumArchiveRemainsBounded(fixtures.resolve("maximum"));
            System.out.println("AI session memory checks passed: " + checks);
        } finally {
            try (var paths = Files.walk(fixtures)) {
                for (Path file : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
    }

    private static void publicHistoryPreservesLongTasks() throws Exception {
        try (AISessionMemory memory = AISessionMemory.inMemory()) {
            memory.configureCompaction(new AIContextCompaction.Settings(AIContextCompaction.Mode.CONTEXT, 6000, 999, 4));
            AIControlConversation conversation = new AIControlConversation(memory);
            conversation.add("user", "goal", "long-task", "Build a safe wooden shelter by the river", null);
            check(memory.setGuidance("long-task", List.of("Never cut the marked oak tree", "Leave the river path open")), "User guidance can be pinned independently of public event retention");
            check(memory.putChecklistStep("long-task", "logs", "Collect 64 logs", true, "Inventory observed 64 logs"), "Verified progress can be recorded on a checklist");
            check(memory.putChecklistStep("long-task", "shelter", "Build the shelter roof", false, ""), "Pending work can be recorded separately");
            for (int index = 0; index < 280; index++) {
                conversation.add("tool", "result", "long-task", "Observed public result " + index + " " + "r".repeat(420), null);
            }
            memory.progress("long-task", "running", 72, "Place the next roof block", "Walls are finished; roof still pending");
            String context = conversation.modelContext("long-task");
            JsonObject model = JsonParser.parseString(context).getAsJsonObject();
            JsonObject current = model.getAsJsonObject("memory").getAsJsonObject("currentTask");
            check(context.contains("safe wooden shelter") && context.contains("Never cut the marked oak tree") && context.contains("Leave the river path open"), "An early goal and guidance survive hundreds of events and compression");
            check(step(current, "logs").get("completed").getAsBoolean() && !step(current, "shelter").get("completed").getAsBoolean(), "Completed and pending checklist entries survive context compression");
            check(context.contains("result 279") && context.contains("roof still pending"), "Recent results and the newest checkpoint remain available to the planner");
            check(conversation.snapshot().size() == 200 && conversation.snapshot().get(0).getAsJsonObject().get("id").getAsLong() > 1, "The public event list remains bounded at 200 entries");
            check(stats(memory).get("compactedEvents").getAsLong() > 0 && !model.getAsJsonObject("compactedSummary").getAsJsonArray("facts").isEmpty(), "A real structured public summary replaces old model context");
            check(stats(memory).get("summaryCharacters").getAsInt() < 2000, "The rolling summary has its own character budget");
            JsonObject detached = memory.state(); detached.getAsJsonArray("tasks").get(0).getAsJsonObject().addProperty("goal", "tampered-goal");
            conversation.snapshot().get(0).getAsJsonObject().addProperty("text", "tampered-event");
            check(!memory.modelContext().contains("tampered"), "JSON snapshots cannot mutate the live memory or event list");
            check(!memory.putChecklistStep("long-task", "shelter", "x".repeat(281), true, ""), "Oversized edits are rejected without replacing existing steps");
            check(!step(task(memory, "long-task"), "shelter").get("completed").getAsBoolean(), "A rejected edit cannot silently mark work as complete");
            check(memory.finishTask("long-task", "completed_unverified", "The model ended this round"), "Unverified completion can be saved explicitly");
            check(!step(task(memory, "long-task"), "goal").get("completed").getAsBoolean(), "A model ending its round does not claim the goal was independently verified");
        }
    }

    private static void reportedInputThreshold() {
        try (var memory = AISessionMemory.inMemory()) {
            check(memory.configureCompaction("tokens", 4000, 1, 8192), "Token threshold can be selected independently of characters and turns");
            var conversation = new AIControlConversation(memory);
            for (int i = 0; i < 15; i++) conversation.add("tool", "result", "usage", "观测".repeat(500), null);
            conversation.recordModelTurn();
            memory.recordInputTokens(0); memory.recordInputTokens(8191);
            check(stats(memory).get("compactions").getAsInt() == 0, "No inferred usage or turn trigger in tokens-only mode");
            memory.recordInputTokens(8192);
            check(stats(memory).get("lastReason").getAsString().equals("tokens") && stats(memory).get("compactions").getAsInt() == 1,
                    "Actual planner input at threshold compacts exactly once");
            memory.modelContext(); memory.modelContext();
            check(stats(memory).get("compactions").getAsInt() == 1, "Status reads cannot replay the last input usage");
            memory.registerSecret("invented-test-key".toCharArray());
            check(stats(memory).getAsJsonObject("settings").get("tokenThreshold").getAsInt() == 8192
                    && stats(memory).get("lastInputTokens").getAsInt() == 8192, "Usage metadata survives archive roundtrip");
            check(!memory.configureCompaction("tokens", 4000, 1, 0) && !memory.configureCompaction("tokens", 4000, 1, 2000001), "Token thresholds are bounded");
            memory.configureCompaction("tokens_or_turns", 4000, 1);
            memory.recordInputTokens(0); conversation.recordModelTurn();
            check(stats(memory).get("lastReason").getAsString().equals("turns") && !stats(memory).get("hasReportedUsage").getAsBoolean(), "Turn fallback handles missing usage");
        }
    }

    private static void compressionModesAndRequestCounting() {
        try (AISessionMemory memory = AISessionMemory.inMemory()) {
            memory.configureCompaction(new AIContextCompaction.Settings(AIContextCompaction.Mode.TURNS, 4000, 2, 2));
            AIControlConversation conversation = new AIControlConversation(memory);
            conversation.add("user", "goal", "turns", "Observe the surroundings", null);
            conversation.recordModelTurn();
            memory.registerSecret("invented-credential-change-during-request".toCharArray());
            conversation.add("assistant", "decision", "turns", "Public decision one", null);
            check(stats(memory).get("totalTurns").getAsInt() == 1, "A request and its public decision count as one model turn");
            conversation.recordModelTurn();
            check(stats(memory).get("lastReason").getAsString().equals("turns"), "Actual request count can trigger compression before the next response");
            conversation.add("assistant", "decision", "turns", "Public decision two", null);
            conversation.recordModelTurn(); // Simulate a failed/research request with no final decision.
            check(stats(memory).get("modelRequests").getAsInt() == 3 && stats(memory).get("totalTurns").getAsInt() == 3, "Failed attempts and research requests are counted without double-counting decisions");
            check(stats(memory).get("publicDecisions").getAsInt() == 2, "Public decision and actual request statistics are distinguishable");
            check(!memory.configureCompaction("unknown", 4000, 2) && !memory.configureCompaction("both", 100, 2), "Invalid mode and context budget settings are rejected");
        }
        try (AISessionMemory memory = AISessionMemory.inMemory()) {
            memory.configureCompaction(new AIContextCompaction.Settings(AIContextCompaction.Mode.CONTEXT, 4000, 1, 2));
            AIControlConversation conversation = new AIControlConversation(memory);
            conversation.add("user", "goal", "context", "Observe", null);
            for (int index = 0; index < 4; index++) conversation.recordModelTurn();
            check(stats(memory).get("compactions").getAsInt() == 0, "Context-only mode ignores the turn threshold while under its context budget");
            for (int index = 0; index < 5; index++) conversation.add("tool", "research", "context", "r".repeat(1800), null);
            check(stats(memory).get("lastReason").getAsString().equals("context"), "Context-only mode compresses when public context grows");
        }
        try (AISessionMemory memory = AISessionMemory.inMemory()) {
            memory.configureCompaction(new AIContextCompaction.Settings(AIContextCompaction.Mode.BOTH, 4000, 1, 2));
            AIControlConversation conversation = new AIControlConversation(memory);
            conversation.add("user", "goal", "both", "Keep this objective", null);
            conversation.recordModelTurn();
            check(stats(memory).get("lastReason").getAsString().equals("turns"), "Both mode honors the turn threshold");
            for (int index = 0; index < 5; index++) conversation.add("tool", "result", "both", "r".repeat(1800), null);
            check(stats(memory).get("lastReason").getAsString().equals("context"), "Both mode also honors the context threshold");
        }
        try (AISessionMemory memory = AISessionMemory.inMemory()) {
            memory.configureCompaction(new AIContextCompaction.Settings(AIContextCompaction.Mode.OFF, 4000, 1, 2));
            AIControlConversation conversation = new AIControlConversation(memory);
            conversation.add("user", "goal", "off", "An objective that must survive the history cap", null);
            for (int index = 0; index < 12; index++) {
                conversation.recordModelTurn();
                conversation.add("assistant", "decision", "off", "d".repeat(1800), null);
            }
            check(stats(memory).get("compactions").getAsInt() == 0, "Off disables both automatic context and turn compression");
            for (int index = 0; index < 200; index++) conversation.add("tool", "result", "off", "Result " + index, null);
            check(stats(memory).get("retentionCompactions").getAsInt() > 0 && memory.modelContext().contains("objective that must survive"), "Off still enforces bounded public storage while preserving the goal as structured memory");
        }
        try (AISessionMemory memory = AISessionMemory.inMemory()) {
            memory.configureCompaction("turns", 4000, 1);
            AIControlConversation conversation = new AIControlConversation(memory);
            conversation.add("user", "goal", "fallback", "Observe", null);
            conversation.add("assistant", "decision", "fallback", "A public response without a request hook", null);
            check(stats(memory).get("totalTurns").getAsInt() == 1 && stats(memory).get("compactions").getAsInt() > 0, "Public decisions provide a fallback count until the request hook is connected");
        }
    }

    private static void checklistAndMemoryEdits() {
        try (AISessionMemory memory = AISessionMemory.inMemory()) {
            check(memory.beginTask("edit", "Collect stone", List.of("Keep at least one pickaxe")), "Task creation accepts a bounded explicit goal and guidance");
            check(memory.editTask("edit", "Collect and store stone", List.of("Keep at least two pickaxes")), "Task edits update the durable objective and guidance");
            check(step(task(memory, "edit"), "goal").get("text").getAsString().equals("Collect and store stone"), "Editing a goal keeps its automatically created checklist label consistent");
            check(!memory.setGuidance("edit", java.util.Collections.nCopies(AISessionMemory.MAX_GUIDANCE + 1, "x")), "A guidance overflow is rejected instead of silently dropping constraints");
            check(task(memory, "edit").getAsJsonArray("guidance").get(0).getAsString().contains("two pickaxes"), "Rejected guidance leaves the prior instructions intact");
            for (int index = 0; index < AISessionMemory.MAX_CHECKLIST_STEPS - 1; index++) {
                check(memory.putChecklistStep("edit", "step-" + index, "Step " + index, false, ""), "A bounded checklist step can be added");
            }
            check(!memory.putChecklistStep("edit", "overflow", "Do not evict unfinished steps", false, ""), "A full checklist rejects a new step without evicting pending work");
            check(memory.setStepCompleted("edit", "step-0", true) && memory.removeChecklistStep("edit", "step-1"), "Checklist completion and explicit removal use limited edit APIs");
            check(memory.putChecklistStep("edit", "replacement", "A replacement step", false, ""), "Explicit step removal releases checklist capacity");
            for (int index = 0; index < AISessionMemory.MAX_NOTES; index++) check(memory.putNote("note-" + index, "Long term preference " + index), "A manual public memory can be added");
            check(!memory.putNote("overflow", "Do not silently lose a memory"), "A full note collection refuses overflow");
            check(memory.removeNote("note-0") && memory.putNote("replacement", "Keep the farm replanted"), "Manual notes can be replaced through explicit remove and add");
        }
        try (AISessionMemory memory = AISessionMemory.inMemory()) {
            for (int index = 0; index < AISessionMemory.MAX_TASKS; index++) check(memory.beginTask("task-" + index, "Unfinished goal " + index, List.of()), "An unfinished goal is accepted within capacity");
            check(!memory.beginTask("overflow", "Must not evict an unfinished goal", List.of()), "A full unfinished task list refuses a new task");
            check(task(memory, "task-0").get("goal").getAsString().equals("Unfinished goal 0"), "The oldest unfinished task remains recoverable when capacity is reached");
            memory.finishTask("task-1", "completed", "Finished");
            check(memory.beginTask("after-finish", "Next goal", List.of()) && !memory.resumeContext("task-0").isEmpty(), "Only a terminal task can be evicted to make room");
        }
    }

    private static void protectedMemoryExceedsSoftTrigger() {
        try (AISessionMemory memory = AISessionMemory.inMemory()) {
            memory.configureCompaction("context", 4000, 50);
            List<String> guidance = new ArrayList<>();
            for (int index = 0; index < 16; index++) guidance.add("Rule " + index + ": " + "g".repeat(300));
            memory.beginTask("protected", "Preserve every explicit rule", guidance);
            AIControlConversation conversation = new AIControlConversation(memory);
            conversation.add("tool", "result", "protected", "A recent observation", null);
            String model = memory.modelContext();
            check(model.contains("Rule 0:") && model.contains("Rule 15:"), "A soft context trigger cannot cut protected user guidance");
            check(stats(memory).get("budgetExceededByProtectedMemory").getAsBoolean(), "Usage explicitly reports when protected memory exceeds the configured trigger");
        }
    }

    private static void inertRestartAndContinuation(Path root) throws Exception {
        UUID id = UUID.randomUUID();
        AISessionMemory memory = AISessionMemory.open(root, id);
        AIControlConversation conversation = new AIControlConversation(); conversation.bindMemory(memory);
        conversation.add("user", "goal", "saved", "Finish the east farm wall", null);
        memory.setGuidance("saved", List.of("Leave the gate open", "Use only cobblestone"));
        memory.putChecklistStep("saved", "east", "Build the east side", true, "East side observed complete");
        memory.putChecklistStep("saved", "north", "Build the north side", false, "Still pending");
        memory.progress("saved", "running", 34, "Navigate to the north side", "East side finished");
        memory.recordResult("saved", "Player reached the north corner");
        memory.putNote("farm", "Use gates rather than breaking the fence");
        memory.configureCompaction("turns", 12_000, 4);
        conversation.recordModelTurn();
        check(await(memory.flushAsync()), "A task checkpoint is saved asynchronously");
        Path directory = directory(root, id), archive = directory.resolve(AISessionStore.FILE_NAME);
        check(Files.size(archive) <= AISessionStore.MAX_FILE_BYTES && Files.readAllLines(archive).size() == 1, "Archives have bounded bytes and are serialized on one line");
        try (var paths = Files.list(directory)) { check(paths.noneMatch(path -> path.getFileName().toString().endsWith(".tmp")), "Successful atomic writes leave no temporary files behind"); }
        check(await(memory.closeAsync()), "Close exposes an awaitable final checkpoint");
        AISessionMemory restored = AISessionMemory.open(root, id);
        try {
            JsonObject saved = task(restored, "saved");
            check(saved.get("state").getAsString().equals("interrupted") && saved.get("resumeRequired").getAsBoolean(), "Restarted live tasks become inert interrupted checkpoints");
            check(saved.get("stepsExecuted").getAsInt() == 34 && saved.getAsJsonArray("guidance").size() == 2, "Task progress and persistent instructions survive restart");
            check(step(saved, "east").get("completed").getAsBoolean() && !step(saved, "north").get("completed").getAsBoolean(), "Completed and pending steps survive restart");
            check(restored.modelContext("saved").contains("north corner") && restored.modelContext("saved").contains("Use gates"), "Long term notes and recent execution results are available after restart");
            check(stats(restored).getAsJsonObject("settings").get("mode").getAsString().equals("turns") && stats(restored).get("modelRequests").getAsInt() == 1, "Compression settings and usage statistics survive restart");
            JsonObject continuation = restored.resumeContext("saved");
            check(continuation.get("requiresExplicitContinue").getAsBoolean() && continuation.get("requiresFreshObservation").getAsBoolean(), "Continuation data requires an explicit request and a fresh observation");
            check(restored.continueTask("saved", "fresh-task") && task(restored, "fresh-task").get("continuedFrom").getAsString().equals("saved"), "Explicit continuation copies the checkpoint into a fresh controller task id");
            restored.progress("fresh-task", "running", 36, "Next fresh action", "Continuing the north side");
            check(task(restored, "fresh-task").get("previousStepsExecuted").getAsLong() == 34
                    && task(restored, "fresh-task").get("totalStepsExecuted").getAsLong() == 36
                    && task(restored, "fresh-task").get("currentStepsExecuted").getAsInt() == 2, "Cumulative controller counters preserve progress without adding the earlier continuation twice");
            restored.setStepCompleted("fresh-task", "north", true);
            check(!step(task(restored, "saved"), "north").get("completed").getAsBoolean(), "Continuation copies checklist state without sharing mutable entries");
            check(!restored.continueTask("saved", "fresh-task"), "Continuation cannot overwrite an existing task id");
        } finally { await(restored.closeAsync()); }
    }

    private static void fullGuidanceAndActiveFocus(Path root) throws Exception {
        UUID id = UUID.randomUUID(); AISessionMemory memory = AISessionMemory.open(root, id);
        List<String> guidance = new ArrayList<>();
        for (int index = 0; index < 40; index++) guidance.add("Persistent rule " + index + ": " + "g".repeat(1000));
        try {
            check(memory.beginTask("current", "Do not lose the first rule", guidance), "All forty classified instructions fit the durable task API");
            memory.beginTask("queued", "A separate queued goal", List.of());
            memory.progress("queued", "queued", 0, "", "Waiting");
            memory.progress("current", "running", 5, "Next action", "Still working");
            check(memory.state().get("activeTaskId").getAsString().equals("current"), "A live progress checkpoint restores focus after another task was queued");
            check(memory.setActiveTask("queued") && memory.setActiveTask("current") && !memory.setActiveTask("missing"), "Explicit context focus selects known tasks without starting them");
            memory.configureCompaction("both", 4000, 1);
            AIControlConversation conversation = new AIControlConversation(memory);
            for (int index = 0; index < 10; index++) {
                conversation.add("tool", "result", "current", "Result " + index, null); conversation.recordModelTurn();
            }
            check(memory.modelContext().contains("Persistent rule 0:") && memory.modelContext().contains("Persistent rule 39:"), "Repeated compression retains both the earliest and latest classified guidance");
            await(memory.flushAsync());
        } finally { await(memory.closeAsync()); }
        AISessionMemory restored = AISessionMemory.open(root, id);
        try {
            JsonArray saved = task(restored, "current").getAsJsonArray("guidance");
            check(saved.size() == 40 && saved.get(0).getAsString().equals(guidance.get(0)) && saved.get(39).getAsString().equals(guidance.get(39)), "All forty full guidance strings survive archive recovery without truncation");
        } finally { await(restored.closeAsync()); }
    }

    private static void sessionIsolation(Path root) throws Exception {
        UUID firstId = UUID.randomUUID(), secondId = UUID.randomUUID();
        AISessionMemory first = AISessionMemory.open(root, firstId), second = AISessionMemory.open(root, secondId), local = AISessionMemory.openLocalControl(root);
        try {
            first.putNote("scope", "First actor private checkpoint"); second.putNote("scope", "Second actor checkpoint"); local.putNote("scope", "Local control checkpoint");
            await(first.flushAsync()); await(second.flushAsync()); await(local.flushAsync());
            check(Files.exists(directory(root, firstId).resolve(AISessionStore.FILE_NAME))
                    && Files.exists(directory(root, secondId).resolve(AISessionStore.FILE_NAME))
                    && Files.exists(directory(root, AISessionMemory.LOCAL_CONTROL_SESSION_ID).resolve(AISessionStore.FILE_NAME)), "Stable actor UUIDs and local control each use their own directory");
            check(!second.modelContext().contains("First actor") && !local.modelContext().contains("Second actor"), "Actor and local-control contexts never share task or note data");
        } finally { await(first.closeAsync()); await(second.closeAsync()); await(local.closeAsync()); }
    }

    private static void pendingMessagesSurviveRestart(Path root) throws Exception {
        UUID id = UUID.randomUUID(); AISessionMemory memory = AISessionMemory.open(root, id);
        String credential = "invented-pending-message-credential";
        List<String> guidance = new ArrayList<>();
        List<AISessionMemory.PendingMessage> pending = new ArrayList<>();
        for (int index = 0; index < 20; index++) {
            guidance.add("Previously classified rule " + index);
            pending.add(new AISessionMemory.PendingMessage("PENDING_RULE_" + index + ": " + credential + " " + "g".repeat(1700), index % 2 == 0));
        }
        try {
            memory.registerSecret(credential.toCharArray());
            memory.configureCompaction(new AIContextCompaction.Settings(AIContextCompaction.Mode.BOTH, 4000, 1, 1));
            check(memory.beginTask("pending-task", "Retain every unclassified instruction", guidance), "A task can reserve twenty slots for classified guidance");
            check(memory.setPendingMessages("pending-task", pending), "Twenty pending messages coexist with twenty classified instructions");
            check(task(memory, "pending-task").getAsJsonArray("guidance").size() == 20, "Saving pending input never promotes it into classified guidance");
            long revision = memory.state().getAsJsonObject("storage").get("revision").getAsLong();
            check(!memory.setPendingMessages("missing", pending) && !memory.setPendingMessages("pending-task", null), "Pending updates reject missing tasks and a null collection");
            check(!memory.setPendingMessages("pending-task", java.util.Collections.nCopies(21, pending.get(0))), "Pending input refuses more than twenty messages");
            check(!memory.setPendingMessages("pending-task", java.util.Arrays.asList((AISessionMemory.PendingMessage) null))
                            && !memory.setPendingMessages("pending-task", List.of(new AISessionMemory.PendingMessage(null, false)))
                            && !memory.setPendingMessages("pending-task", List.of(new AISessionMemory.PendingMessage(" ", false)))
                            && !memory.setPendingMessages("pending-task", List.of(new AISessionMemory.PendingMessage("x".repeat(2001), false))),
                    "Invalid pending records are rejected as a whole without truncating their instructions");
            List<String> tooMuchGuidance = java.util.Collections.nCopies(21, "Would exceed the shared forty-message limit");
            check(!memory.setGuidance("pending-task", tooMuchGuidance)
                            && !memory.editTask("pending-task", "Rejected replacement goal", tooMuchGuidance)
                            && !memory.beginTask("pending-task", "Rejected replacement goal", tooMuchGuidance),
                    "Every guidance edit respects the pending-plus-guidance total limit");
            check(memory.state().getAsJsonObject("storage").get("revision").getAsLong() == revision
                            && task(memory, "pending-task").get("goal").getAsString().equals("Retain every unclassified instruction"),
                    "Rejected combined-limit edits do not mutate or schedule a partial checkpoint");
            JsonArray detached = memory.resumeContext("pending-task").getAsJsonArray("pendingMessages");
            detached.get(0).getAsJsonObject().addProperty("text", "tampered pending input");
            List<AISessionMemory.PendingMessage> callerList = new ArrayList<>(pending);
            check(memory.setPendingMessages("pending-task", callerList), "Replacing pending input accepts an independent caller-owned list");
            callerList.clear();
            check(task(memory, "pending-task").getAsJsonArray("pendingMessages").size() == 20
                            && !memory.modelContext().contains("tampered pending input"), "Pending snapshots and input lists cannot mutate stored message order or content");
            AIControlConversation conversation = new AIControlConversation(memory);
            for (int index = 0; index < 220; index++) conversation.add("tool", "result", "pending-task", "Other public observation " + index, null);
            memory.progress("pending-task", "paused", 3, "Wait for classification", "Unclassified instructions remain pending");
            String context = memory.modelContext("pending-task");
            check(context.contains("PENDING_RULE_0:") && context.contains("PENDING_RULE_19:") && !context.contains(credential),
                    "Compaction and public history eviction preserve the first and last sanitized pending instruction");
            check(await(memory.flushAsync()), "Pending checkpoints can be flushed through the normal bounded archive writer");
            check(!Files.readString(directory(root, id).resolve(AISessionStore.FILE_NAME)).contains(credential)
                            && !Files.readString(directory(root, id).resolve(AISessionStore.BACKUP_NAME)).contains(credential),
                    "Neither primary nor backup archives contain credentials embedded in pending input");
        } finally { await(memory.closeAsync()); }
        AISessionMemory restored = AISessionMemory.open(root, id);
        try {
            JsonObject saved = restored.resumeContext("pending-task");
            check(saved.get("state").getAsString().equals("interrupted") && saved.getAsJsonArray("pendingMessages").size() == 20,
                    "Restart keeps all pending messages inert until an explicit continuation");
            for (int index = 0; index < pending.size(); index++) {
                JsonObject message = saved.getAsJsonArray("pendingMessages").get(index).getAsJsonObject();
                check(message.get("text").getAsString().equals(pending.get(index).text().replace(credential, "[redacted]"))
                                && message.get("autonomous").getAsBoolean() == pending.get(index).autonomous(),
                        "Restart preserves full pending text, order and per-message execution preference after sanitizing");
            }
            check(restored.continueTask("pending-task", "continued-pending"), "Explicit continuation copies the pending checkpoint");
            check(restored.resumeContext("continued-pending").getAsJsonArray("pendingMessages").equals(saved.getAsJsonArray("pendingMessages")),
                    "Continuation retains every unclassified message without sharing mutable JSON");
            check(!restored.setGuidance("continued-pending", java.util.Collections.nCopies(40, "Classified rule")),
                    "Classifying guidance requires clearing the old pending batch before replacing it");
            check(restored.setPendingMessages("continued-pending", List.of())
                            && restored.setGuidance("continued-pending", java.util.Collections.nCopies(40, "Classified rule")),
                    "Clear-then-classify applies forty accepted rules without transient double counting");
            check(!restored.setPendingMessages("continued-pending", List.of(new AISessionMemory.PendingMessage("Would be the forty-first message", false)))
                            && restored.resumeContext("pending-task").getAsJsonArray("pendingMessages").size() == 20,
                    "New input respects the shared limit and edits to a continuation preserve its source checkpoint");
        } finally { await(restored.closeAsync()); }
    }

    private static void legacyArchiveWithoutPendingMessages(Path root) throws Exception {
        UUID id = UUID.randomUUID(); AISessionMemory memory = AISessionMemory.open(root, id);
        memory.beginTask("legacy", "A v1 goal must remain recoverable", List.of("Keep the old classified instruction"));
        memory.putChecklistStep("legacy", "remaining", "A pending old checklist step", false, "");
        await(memory.closeAsync());
        Path archive = directory(root, id).resolve(AISessionStore.FILE_NAME);
        JsonObject old = JsonParser.parseString(Files.readString(archive)).getAsJsonObject();
        for (var value : old.getAsJsonArray("tasks")) value.getAsJsonObject().remove("pendingMessages");
        Files.writeString(archive, old.toString());
        Files.writeString(directory(root, id).resolve(AISessionStore.BACKUP_NAME), old.toString());
        AISessionMemory restored = AISessionMemory.open(root, id);
        try {
            JsonObject saved = restored.resumeContext("legacy");
            check(restored.state().getAsJsonObject("storage").get("recovery").getAsString().equals("loaded"),
                    "A v1 archive missing pendingMessages loads normally rather than being treated as corrupt");
            check(saved.getAsJsonArray("pendingMessages").isEmpty() && saved.getAsJsonArray("guidance").size() == 1
                            && saved.get("goal").getAsString().equals("A v1 goal must remain recoverable") && !step(saved, "remaining").get("completed").getAsBoolean(),
                    "Legacy archives default to an empty pending list while preserving goal, guidance and checklist");
            try (var files = Files.list(directory(root, id))) { check(files.noneMatch(path -> path.getFileName().toString().contains(".corrupt-")), "Compatible v1 input is never quarantined"); }
            check(restored.continueTask("legacy", "continued-legacy") && restored.resumeContext("continued-legacy").getAsJsonArray("pendingMessages").isEmpty(),
                    "A legacy checkpoint can still be explicitly continued with an empty pending batch");
        } finally { await(restored.closeAsync()); }
    }

    private static void publicOnlyAndCredentialRedaction(Path root) throws Exception {
        UUID id = UUID.randomUUID();
        AISessionMemory memory = AISessionMemory.open(root, id);
        String exact = "invented-opaque-key-for-memory-tests", token = "invented-account-token-for-memory-tests";
        try {
            memory.registerSecret(exact.toCharArray()); memory.registerSecret(token.toCharArray());
            AIControlConversation conversation = new AIControlConversation(memory);
            conversation.add("user", "goal", "redaction", "Continue safely " + exact, null);
            JsonObject details = new JsonObject(); details.addProperty("summary", "Public summary " + token); details.addProperty("decision", "Public decision");
            details.addProperty("analysis", "PRIVATE_CHAIN_MUST_NOT_BE_PERSISTED"); details.addProperty("thinking", "PRIVATE_THINKING_MUST_NOT_BE_PERSISTED");
            details.addProperty("apiKey", exact); details.addProperty("access_token", token);
            JsonObject action = new JsonObject(); action.addProperty("type", "observe"); action.addProperty("access_token", token); details.add("action", action);
            conversation.add("assistant", "decision", "redaction", "Public output " + exact + " Authorization: Bearer fixture-bearer-token", details);
            memory.putNote("headers", "api_key=\"fixture-key-value\" refresh_token='fixture-refresh-value' sk-proj-abcdefghijk12345");
            memory.putNote("jwt", "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJmaXh0dXJlIn0.fakeSignature123");
            memory.putNote("url", "https://fixture-user:fixture-url-password@example.invalid/path; API key is fixture-worded-key");
            await(memory.flushAsync());
            String publicData = memory.state() + memory.modelContext() + conversation.snapshot();
            String main = Files.readString(directory(root, id).resolve(AISessionStore.FILE_NAME));
            String backup = Files.readString(directory(root, id).resolve(AISessionStore.BACKUP_NAME));
            for (String secret : List.of(exact, token, "fixture-bearer-token", "fixture-key-value", "fixture-refresh-value", "sk-proj-abcdefghijk12345", "fakeSignature123", "fixture-url-password", "fixture-worded-key", "PRIVATE_CHAIN_MUST_NOT_BE_PERSISTED", "PRIVATE_THINKING_MUST_NOT_BE_PERSISTED")) {
                check(!publicData.contains(secret) && !main.contains(secret) && !backup.contains(secret), "Credentials and non-public reasoning cannot enter public state, model memory, or archives");
            }
            check(task(memory, "redaction").get("publicSummary").getAsString().contains("Public summary")
                    && task(memory, "redaction").get("publicDecision").getAsString().equals("Public decision"), "Only public summary and decision fields are retained from model explanations");
            String late = "invented-late-protected-value";
            memory.putNote("late", late); await(memory.flushAsync()); memory.registerSecret(late.toCharArray()); await(memory.flushAsync());
            check(!Files.readString(directory(root, id).resolve(AISessionStore.FILE_NAME)).contains(late)
                    && !Files.readString(directory(root, id).resolve(AISessionStore.BACKUP_NAME)).contains(late), "Registering a protected value also scrubs existing state and replaces its backup");
        } finally { await(memory.closeAsync()); }
    }

    private static void corruptRecoveryAndBounds(Path root) throws Exception {
        UUID id = UUID.randomUUID();
        AISessionMemory memory = AISessionMemory.open(root, id);
        memory.beginTask("recovery", "Keep the original task", List.of()); memory.putNote("revision", "first"); await(memory.flushAsync());
        memory.putNote("revision", "second"); await(memory.flushAsync()); await(memory.closeAsync());
        Path directory = directory(root, id), main = directory.resolve(AISessionStore.FILE_NAME);
        String broken = "{broken fixture archive"; Files.writeString(main, broken, StandardCharsets.UTF_8);
        AISessionMemory recovered = AISessionMemory.open(root, id);
        try {
            check(recovered.state().getAsJsonObject("storage").get("recovery").getAsString().equals("recovered_backup"), "A malformed primary archive recovers the previous valid checkpoint");
            check(recovered.modelContext().contains("original task") && recovered.modelContext().contains("first"), "Backup recovery preserves the durable goal and earlier memory");
            try (var files = Files.list(directory)) {
                Path retained = files.filter(path -> path.getFileName().toString().startsWith("memory.json.corrupt-")).findFirst().orElseThrow();
                check(Files.readString(retained).equals(broken), "The damaged archive is preserved byte-for-byte for inspection");
            }
            await(recovered.flushAsync());
        } finally { await(recovered.closeAsync()); }
        Files.writeString(main, "[".repeat(32) + "0" + "]".repeat(32));
        AISessionMemory deep = AISessionMemory.open(root, id);
        check(deep.state().getAsJsonObject("storage").get("recovery").getAsString().equals("recovered_backup"), "Excessive JSON nesting is rejected before the parser sees it"); await(deep.closeAsync());
        String valid = Files.readString(main);
        Files.writeString(main, "\n".repeat(AISessionStore.MAX_FILE_LINES + 1) + valid);
        AISessionMemory lines = AISessionMemory.open(root, id);
        check(lines.state().getAsJsonObject("storage").get("recovery").getAsString().equals("recovered_backup"), "Archive line limits apply even to otherwise valid JSON"); await(lines.closeAsync());
        try (FileChannel channel = FileChannel.open(main, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            channel.position(AISessionStore.MAX_FILE_BYTES); channel.write(ByteBuffer.wrap(new byte[]{' '}));
        }
        AISessionMemory oversized = AISessionMemory.open(root, id);
        check(oversized.state().getAsJsonObject("storage").get("recovery").getAsString().equals("recovered_backup"), "Oversized archives are preserved and rejected without unbounded reads"); await(oversized.closeAsync());
        JsonObject invalidSequence = JsonParser.parseString(Files.readString(main)).getAsJsonObject();
        invalidSequence.addProperty("sequence", Long.MAX_VALUE); Files.writeString(main, invalidSequence.toString());
        AISessionMemory overflowing = AISessionMemory.open(root, id);
        check(overflowing.state().getAsJsonObject("storage").get("recovery").getAsString().equals("recovered_backup"), "Impossible event counters cannot overflow a restored conversation"); await(overflowing.closeAsync());
        JsonObject foreign = JsonParser.parseString(Files.readString(main)).getAsJsonObject();
        foreign.addProperty("sessionId", UUID.randomUUID().toString()); Files.writeString(main, foreign.toString());
        AISessionMemory wrongSession = AISessionMemory.open(root, id);
        check(wrongSession.state().getAsJsonObject("storage").get("recovery").getAsString().equals("recovered_backup"), "A valid archive from a different actor cannot be loaded under this stable session id"); await(wrongSession.closeAsync());
        Files.writeString(main, "{\"version\":999}"); Files.writeString(directory.resolve(AISessionStore.BACKUP_NAME), "null");
        AISessionMemory bothBroken = AISessionMemory.open(root, id);
        check(bothBroken.state().getAsJsonObject("storage").get("recovery").getAsString().equals("corrupt_retained")
                && bothBroken.state().getAsJsonArray("tasks").isEmpty(), "Two bad archives are retained and yield an empty inert memory"); await(bothBroken.closeAsync());
    }

    private static void failedWritesAreRetryable(Path root) throws Exception {
        UUID id = UUID.randomUUID(); Path blocked = directory(root, id);
        Files.createDirectories(blocked.getParent()); Files.writeString(blocked, "fixture blocks the session directory");
        AISessionMemory memory = AISessionMemory.open(root, id);
        try {
            memory.beginTask("io-task", "Keep this task despite a disk failure", List.of());
            check(!await(memory.flushAsync()) && memory.state().getAsJsonObject("storage").get("state").getAsString().equals("io_error"), "Write failure is exposed as a fixed public status without exception or request content");
            check(memory.modelContext().contains("despite a disk failure"), "Failed persistence does not discard the live task checkpoint");
            Files.delete(blocked); Files.createDirectory(blocked);
            check(await(memory.flushAsync()) && Files.exists(blocked.resolve(AISessionStore.FILE_NAME)), "An explicit later flush retries a failed checkpoint");
        } finally { await(memory.closeAsync()); }
    }

    private static void coalescedConcurrentCheckpoints(Path root) throws Exception {
        UUID id = UUID.randomUUID(); AISessionMemory memory = AISessionMemory.open(root, id);
        AtomicBoolean reading = new AtomicBoolean(true);
        AtomicInteger reads = new AtomicInteger();
        CompletableFuture<Void> reader = CompletableFuture.runAsync(() -> {
            Path archive = directory(root, id).resolve(AISessionStore.FILE_NAME);
            while (reading.get()) {
                if (!Files.exists(archive)) { Thread.onSpinWait(); continue; }
                try {
                    JsonParser.parseString(Files.readString(archive)).getAsJsonObject();
                    reads.incrementAndGet();
                } catch (Exception failure) { throw new AssertionError("Concurrent readers must only see complete atomic snapshots", failure); }
            }
        });
        try {
            memory.beginTask("parallel", "Remember final progress", List.of());
            List<CompletableFuture<Void>> updates = new ArrayList<>();
            for (int worker = 0; worker < 4; worker++) {
                int threadIndex = worker;
                updates.add(CompletableFuture.runAsync(() -> {
                    for (int index = 0; index < 30; index++) {
                        memory.recordResult("parallel", "Worker " + threadIndex + " public result " + index);
                        if (index % 7 == 0) memory.flushAsync().join();
                    }
                }));
            }
            CompletableFuture.allOf(updates.toArray(CompletableFuture[]::new)).get(10, TimeUnit.SECONDS);
            memory.progress("parallel", "paused", 120, "Final action", "Final checkpoint after all concurrent updates");
            check(await(memory.flushAsync()), "Concurrent checkpoint updates are coalesced into a valid final save");
            JsonObject saved = JsonParser.parseString(Files.readString(directory(root, id).resolve(AISessionStore.FILE_NAME))).getAsJsonObject();
            check(saved.getAsJsonArray("tasks").get(0).getAsJsonObject().get("stepsExecuted").getAsInt() == 120, "The last explicit checkpoint wins over earlier queued saves");
            check(!memory.state().getAsJsonObject("storage").get("dirty").getAsBoolean(), "A completed final flush reports no unsaved revision");
        } finally { reading.set(false); reader.get(10, TimeUnit.SECONDS); await(memory.closeAsync()); }
        check(reads.get() > 0, "Atomic replacement remains parseable to a concurrent reader across repeated saves");
    }

    private static void maximumArchiveRemainsBounded(Path root) throws Exception {
        UUID id = UUID.randomUUID(); AISessionMemory memory = AISessionMemory.open(root, id);
        memory.configureCompaction("off", 4000, 1000);
        String characters = "界".repeat(4000);
        List<String> guidance = java.util.Collections.nCopies(AISessionMemory.MAX_GUIDANCE, characters.substring(0, 2000));
        AIControlConversation conversation = new AIControlConversation(memory);
        try {
            for (int index = 0; index < AISessionMemory.MAX_TASKS; index++) {
                String taskId = "capacity-" + index;
                memory.beginTask(taskId, characters.substring(0, 2000), index % 2 == 0 ? guidance : guidance.subList(0, 20));
                if (index % 2 != 0) {
                    List<AISessionMemory.PendingMessage> pending = new ArrayList<>();
                    for (int message = 0; message < 20; message++) pending.add(new AISessionMemory.PendingMessage(characters.substring(0, 2000), message % 2 == 0));
                    check(memory.setPendingMessages(taskId, pending), "Maximum-size pending batches share the same forty-message bound as classified guidance");
                }
                for (int step = 1; step < AISessionMemory.MAX_CHECKLIST_STEPS; step++) {
                    memory.putChecklistStep(taskId, "step-" + step, characters.substring(0, 280), false, characters.substring(0, 400));
                }
                for (int result = 0; result < 8; result++) memory.recordResult(taskId, result + characters.substring(0, 499));
                for (int message = 0; message < 8; message++) conversation.add("user", "message", taskId, characters.substring(0, 2000), null);
                JsonObject details = new JsonObject(); details.addProperty("summary", characters.substring(0, 2000)); details.addProperty("decision", characters.substring(0, 2000));
                conversation.add("assistant", "decision", taskId, characters, details);
                memory.progress(taskId, "paused", 9, characters.substring(0, 600), characters.substring(0, 2000));
            }
            for (int index = 0; index < AISessionMemory.MAX_NOTES; index++) memory.putNote("capacity-note-" + index, characters.substring(0, 1000));
            JsonObject details = new JsonObject(); details.addProperty("summary", characters.substring(0, 2000)); details.addProperty("decision", characters.substring(0, 2000));
            // Fill every public event slot as well, without changing any pinned task instructions or checklist.
            for (int index = 0; index < AISessionMemory.MAX_MESSAGES; index++) conversation.add("system", "status", "capacity-0", characters, details);
            check(await(memory.flushAsync()), "A fully populated archive with forty full-width classified or pending instructions per task fits its byte limit");
            Path archive = directory(root, id).resolve(AISessionStore.FILE_NAME);
            check(Files.size(archive) <= AISessionStore.MAX_FILE_BYTES && Files.readAllLines(archive).size() == 1, "Worst-case bounded collections remain within the archive size and line limits");
        } finally { await(memory.closeAsync()); }
        AISessionMemory restored = AISessionMemory.open(root, id);
        try {
            JsonArray tasks = restored.state().getAsJsonArray("tasks");
            check(tasks.size() == AISessionMemory.MAX_TASKS && tasks.get(0).getAsJsonObject().getAsJsonArray("guidance").size() == AISessionMemory.MAX_GUIDANCE
                    && tasks.get(0).getAsJsonObject().getAsJsonArray("checklist").size() == AISessionMemory.MAX_CHECKLIST_STEPS,
                    "A maximum-size checkpoint restores all unfinished tasks, guidance and checklist steps");
            check(tasks.get(1).getAsJsonObject().getAsJsonArray("guidance").size() == 20
                            && tasks.get(1).getAsJsonObject().getAsJsonArray("pendingMessages").size() == 20,
                    "Maximum-size archives restore every pending instruction alongside classified guidance");
        } finally { await(restored.closeAsync()); }
    }

    private static JsonObject stats(AISessionMemory memory) { return memory.state().getAsJsonObject("compaction"); }
    private static JsonObject task(AISessionMemory memory, String id) {
        for (var entry : memory.state().getAsJsonArray("tasks")) if (entry.getAsJsonObject().get("id").getAsString().equals(id)) return entry.getAsJsonObject();
        throw new AssertionError("Expected task is missing");
    }
    private static JsonObject step(JsonObject task, String id) {
        for (var entry : task.getAsJsonArray("checklist")) if (entry.getAsJsonObject().get("id").getAsString().equals(id)) return entry.getAsJsonObject();
        throw new AssertionError("Expected checklist step is missing");
    }
    private static Path directory(Path root, UUID id) { return root.resolve("ai").resolve("sessions").resolve(id.toString()); }
    private static boolean await(CompletableFuture<Boolean> future) throws Exception { return future.get(10, TimeUnit.SECONDS); }
    private static void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
}
