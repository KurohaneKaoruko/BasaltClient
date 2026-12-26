package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Public session memory and task checkpoints. No API credentials, provider response IDs, or executable actions are stored.
 * Mutations only schedule a coalesced background save. Call flushAsync off the client thread before process shutdown.
 * One live instance must own a session directory; stopping an AI actor need not close its memory.
 */
public final class AISessionMemory implements AutoCloseable {
    public static final UUID LOCAL_CONTROL_SESSION_ID = UUID.nameUUIDFromBytes("basalt:ai:local-control".getBytes(StandardCharsets.UTF_8));
    public static final int MAX_MESSAGES = 200, MAX_TASKS = 24, MAX_CHECKLIST_STEPS = 48, MAX_GUIDANCE = 40, MAX_NOTES = 16;
    public static final int MAX_PENDING_MESSAGES = 20;

    /** Untrusted, unclassified user input. Memory never promotes it into guidance or executes it. */
    public record PendingMessage(String text, boolean autonomous) { }

    private static final int MAX_RECENT_RESULTS = 8;
    private static final int MAX_RECENT_USER_MESSAGES = 8;
    private static final Set<String> TERMINAL = Set.of("completed", "completed_unverified", "cancelled", "failed", "rejected", "continued");
    private static final ScheduledThreadPoolExecutor WRITER = createWriter();
    private final UUID sessionId;
    private final AISessionStore store;
    private final AIMemorySanitizer sanitizer = new AIMemorySanitizer();
    private Deque<JsonObject> events = new ArrayDeque<>();
    private Map<String, Task> tasks = new LinkedHashMap<>();
    private Map<String, String> notes = new LinkedHashMap<>();
    private AIContextCompaction compaction = new AIContextCompaction();
    private String activeTaskId = "", storageState = "memory_only", recovery = "";
    private long sequence, revision, savedRevision, lastSavedAt;
    private boolean closed, writeBlocked, resetBackup;
    private ScheduledFuture<?> pendingSave;

    private AISessionMemory(UUID sessionId, AISessionStore store) {
        this.sessionId = Objects.requireNonNull(sessionId);
        this.store = store;
    }

    public static AISessionMemory inMemory() { return new AISessionMemory(UUID.randomUUID(), null); }

    /** basaltDataDirectory is the mod's basalt directory, not the Minecraft root or the sessions directory. */
    public static AISessionMemory open(Path basaltDataDirectory, UUID stableSessionId) {
        Objects.requireNonNull(basaltDataDirectory); Objects.requireNonNull(stableSessionId);
        return openSessionDirectory(basaltDataDirectory.resolve("ai").resolve("sessions").resolve(stableSessionId.toString()), stableSessionId);
    }

    /** Alternate entrypoint when the caller has already resolved basalt/ai/sessions/<stable UUID>. */
    public static AISessionMemory openSessionDirectory(Path sessionDirectory, UUID stableSessionId) {
        Objects.requireNonNull(sessionDirectory); Objects.requireNonNull(stableSessionId);
        AISessionStore store = new AISessionStore(sessionDirectory);
        AISessionMemory memory = new AISessionMemory(stableSessionId, store);
        memory.recovery = store.load(root -> { memory.restore(root, true); return memory.archive(); });
        memory.writeBlocked = memory.recovery.equals("recovery_blocked") || memory.recovery.equals("io_error");
        memory.storageState = memory.writeBlocked ? memory.recovery : "ready";
        if (memory.recovery.equals("loaded") || memory.recovery.equals("recovered_backup") || memory.recovery.equals("corrupt_retained")) {
            memory.changed();
        }
        return memory;
    }

    public static AISessionMemory openLocalControl(Path basaltDataDirectory) { return open(basaltDataDirectory, LOCAL_CONTROL_SESSION_ID); }

    public static CompletableFuture<AISessionMemory> openAsync(Path basaltDataDirectory, UUID stableSessionId) {
        return CompletableFuture.supplyAsync(() -> open(basaltDataDirectory, stableSessionId), WRITER);
    }

    public UUID sessionId() { return sessionId; }

    /** Register every model key/account token/custom credential before recording any associated public text. */
    public synchronized void registerSecret(char[] credential) {
        ensureOpen();
        sanitizer.registerSecret(credential);
        // Re-sanitize all existing public fields as well, without serializing the protected-value list.
        boolean requestCounted = compaction.requestCounted();
        restore(archive(), false);
        compaction.requestCounted(requestCounted);
        resetBackup = true;
        changed();
    }

    public synchronized void configureCompaction(AIContextCompaction.Settings settings) {
        ensureOpen(); Objects.requireNonNull(settings);
        compaction.configure(settings);
        compaction.evaluate(events, protectedContext(activeTaskId).toString().length());
        changed();
    }

    public synchronized boolean configureCompaction(String mode, int contextCharacters, int turnThreshold) {
        return configureCompaction(mode, contextCharacters, turnThreshold, compaction.settings().tokenThreshold());
    }

    public synchronized boolean configureCompaction(String mode, int contextCharacters, int turnThreshold, int tokenThreshold) {
        try {
            configureCompaction(new AIContextCompaction.Settings(AIContextCompaction.Mode.parse(mode), contextCharacters,
                    turnThreshold, compaction.settings().recentMessages(), tokenThreshold));
            return true;
        } catch (IllegalArgumentException invalid) { return false; }
    }

    /** Count every actual planning/research request, including attempts that later fail. */
    public synchronized void recordModelTurn() {
        ensureOpen();
        compaction.recordModelTurn(events, protectedContext(activeTaskId).toString().length());
        changed();
    }

    synchronized void recordInputTokens(int tokens) {
        ensureOpen();
        compaction.recordInputTokens(tokens, events, protectedContext(activeTaskId).toString().length());
        changed();
    }

    public synchronized boolean compactNow() {
        ensureOpen();
        boolean result = compaction.compact(events, protectedContext(activeTaskId).toString().length(), "manual");
        if (result) changed();
        return result;
    }

    synchronized void addEvent(String role, String kind, String taskId, String text, JsonObject details) {
        ensureOpen();
        JsonObject event = sanitizer.event(++sequence, role, kind, taskId, text, System.currentTimeMillis(), details);
        events.addLast(event);
        observeEvent(event);
        int pinnedCharacters = protectedContext(activeTaskId).toString().length();
        compaction.added(event, events, pinnedCharacters);
        while (events.size() > MAX_MESSAGES) {
            compaction.retainBeforeRemoval(events.getFirst(), events, pinnedCharacters);
            events.removeFirst();
        }
        changed();
    }

    public synchronized JsonArray conversation() {
        JsonArray result = new JsonArray();
        for (JsonObject event : events) result.add(event.deepCopy());
        return result;
    }

    public synchronized String modelContext() { return modelContext(activeTaskId); }

    public synchronized String modelContext(String taskId) {
        JsonObject pinned = protectedContext(taskId);
        long before = AIMemorySanitizer.number(compaction.status(), "compactions", 0);
        compaction.evaluate(events, pinned.toString().length());
        if (AIMemorySanitizer.number(compaction.status(), "compactions", 0) != before) changed();
        return compaction.context(events, pinned).toString();
    }

    public synchronized boolean beginTask(String id, String goal, List<String> guidance) {
        ensureOpen();
        if (!validText(goal, 2000, false) || !validGuidance(guidance) || !sanitizer.validId(id)) return false;
        Task task = tasks.get(id);
        if (task != null && guidance.size() + task.pendingMessages.size() > MAX_GUIDANCE) return false;
        if (task == null) {
            if (!makeTaskRoom()) return false;
            task = new Task(id, sanitizer.text(goal, 2000));
            tasks.put(id, task);
        }
        updateGoal(task, sanitizer.text(goal, 2000));
        task.guidance = cleanStrings(guidance, 2000);
        task.state = "planning"; task.resumeRequired = false; task.updatedAt = System.currentTimeMillis();
        activeTaskId = id;
        changed();
        return true;
    }

    public synchronized boolean beginTask(String id, String goal, String guidance) {
        return beginTask(id, goal, guidance == null || guidance.isBlank() ? List.of() : List.of(guidance));
    }

    public synchronized boolean setGuidance(String taskId, List<String> guidance) {
        ensureOpen();
        Task task = tasks.get(taskId);
        if (task == null || !validGuidance(guidance) || guidance.size() + task.pendingMessages.size() > MAX_GUIDANCE) return false;
        List<String> clean = cleanStrings(guidance, 2000);
        if (!task.guidance.equals(clean)) { task.guidance = clean; touch(task); }
        return true;
    }

    /** Preserve every pending item in order; clear this list before applying the planner's classified guidance. */
    public synchronized boolean setPendingMessages(String taskId, List<PendingMessage> messages) {
        ensureOpen();
        Task task = tasks.get(taskId);
        if (task == null || messages == null || messages.size() > MAX_PENDING_MESSAGES
                || task.guidance.size() + messages.size() > MAX_GUIDANCE) return false;
        List<PendingMessage> clean = new ArrayList<>();
        for (PendingMessage message : messages) {
            if (message == null || !validText(message.text(), 2000, false)) return false;
            String text = sanitizer.text(message.text(), 2000);
            if (text.isBlank()) return false;
            clean.add(new PendingMessage(text, message.autonomous()));
        }
        if (!task.pendingMessages.equals(clean)) { task.pendingMessages = clean; touch(task); }
        return true;
    }

    public synchronized boolean editTask(String taskId, String goal, List<String> guidance) {
        ensureOpen();
        Task task = tasks.get(taskId);
        if (task == null || !validText(goal, 2000, false) || !validGuidance(guidance)
                || guidance.size() + task.pendingMessages.size() > MAX_GUIDANCE) return false;
        updateGoal(task, sanitizer.text(goal, 2000)); task.guidance = cleanStrings(guidance, 2000);
        touch(task);
        return true;
    }

    /** stepsExecuted is cumulative across explicit continuations. Progress does not verify the intended world result. */
    public synchronized boolean progress(String taskId, String state, int stepsExecuted, String lastAction, String publicSummary) {
        ensureOpen();
        Task task = tasks.get(taskId);
        if (task == null || state == null || !state.matches("[a-z_]{1,48}") || stepsExecuted < 0) return false;
        String action = sanitizer.text(lastAction, 600), summary = sanitizer.text(publicSummary, 2000);
        boolean focus = !state.equals("queued") && !TERMINAL.contains(state) && !activeTaskId.equals(taskId);
        boolean updated = focus || !task.state.equals(state) || task.stepsExecuted != stepsExecuted || !task.lastAction.equals(action)
                || !summary.isBlank() && !task.publicSummary.equals(summary);
        if (!updated) return true;
        task.state = state; task.stepsExecuted = stepsExecuted; task.lastAction = action;
        if (focus) activeTaskId = taskId;
        if (!summary.isBlank()) task.publicSummary = summary;
        touch(task);
        return true;
    }

    /** Selects the task used for automatic compression and default modelContext(); never starts execution. */
    public synchronized boolean setActiveTask(String taskId) {
        ensureOpen();
        if (!tasks.containsKey(taskId)) return false;
        if (!activeTaskId.equals(taskId)) { activeTaskId = taskId; changed(); }
        return true;
    }

    public synchronized boolean finishTask(String taskId, String state, String publicSummary) {
        Task task = tasks.get(taskId);
        if (task == null || !TERMINAL.contains(state)) return false;
        if (!progress(taskId, state, task.stepsExecuted, task.lastAction, publicSummary)) return false;
        task.resumeRequired = false;
        if (state.equals("completed") && task.checklist.containsKey("goal")) task.checklist.get("goal").completed = true;
        touch(task);
        return true;
    }

    /** Explicit planner/user checklist hook; a public decision alone never checks a step as completed. */
    public synchronized boolean putChecklistStep(String taskId, String stepId, String text, boolean completed, String publicResult) {
        ensureOpen();
        Task task = tasks.get(taskId);
        if (task == null || !sanitizer.validId(stepId) || !validText(text, 280, false)
                || !validText(publicResult, 400, true)) return false;
        Step step = task.checklist.get(stepId);
        if (step == null && task.checklist.size() >= MAX_CHECKLIST_STEPS) return false;
        task.checklist.put(stepId, new Step(stepId, sanitizer.text(text, 280), completed, sanitizer.text(publicResult, 400)));
        touch(task);
        return true;
    }

    public synchronized boolean setStepCompleted(String taskId, String stepId, boolean completed) {
        ensureOpen();
        Task task = tasks.get(taskId);
        Step step = task == null ? null : task.checklist.get(stepId);
        if (step == null) return false;
        if (step.completed != completed) { step.completed = completed; touch(task); }
        return true;
    }

    public synchronized boolean removeChecklistStep(String taskId, String stepId) {
        ensureOpen();
        Task task = tasks.get(taskId);
        if (task == null || task.checklist.remove(stepId) == null) return false;
        touch(task); return true;
    }

    public synchronized boolean recordResult(String taskId, String publicResult) {
        ensureOpen();
        Task task = tasks.get(taskId);
        if (task == null || publicResult == null || publicResult.isBlank()) return false;
        String result = sanitizer.text(publicResult, 500);
        if (!result.equals(task.recentResults.peekLast())) { task.recentResults.addLast(result); trim(task.recentResults, MAX_RECENT_RESULTS); touch(task); }
        return true;
    }

    public synchronized boolean putNote(String id, String text) {
        ensureOpen();
        if (!sanitizer.validId(id) || !validText(text, 1000, false) || !notes.containsKey(id) && notes.size() >= MAX_NOTES) return false;
        String value = sanitizer.text(text, 1000);
        if (!value.equals(notes.put(id, value))) changed();
        return true;
    }

    public synchronized boolean removeNote(String id) {
        ensureOpen();
        if (notes.remove(id) == null) return false;
        changed(); return true;
    }

    /** Detached, read-only continuation data. This never starts, queues, confirms, or executes a task. */
    public synchronized JsonObject resumeContext(String taskId) {
        Task task = tasks.get(taskId);
        if (task == null) return new JsonObject();
        JsonObject result = task.json(false);
        result.addProperty("requiresExplicitContinue", true);
        result.addProperty("requiresFreshObservation", true);
        return result;
    }

    /** Copy a checkpoint after the controller has accepted an explicit continue request with a fresh task UUID. */
    public synchronized boolean continueTask(String previousTaskId, String newTaskId) {
        ensureOpen();
        Task previous = tasks.get(previousTaskId);
        if (previous == null || tasks.containsKey(newTaskId) || !sanitizer.validId(newTaskId) || !makeTaskRoom()) return false;
        Task next = readTask(previous.json(false), false);
        next.id = newTaskId; next.createdAt = next.updatedAt = System.currentTimeMillis();
        next.state = "planning"; next.resumeRequired = false; next.continuedFrom = previousTaskId;
        next.previousStepsExecuted = previous.stepsExecuted;
        next.stepsExecuted = previous.stepsExecuted;
        tasks.put(newTaskId, next);
        previous.state = "continued"; previous.resumeRequired = false;
        activeTaskId = newTaskId;
        touch(next);
        return true;
    }

    /** Every returned JSON tree is detached; edits must use the bounded mutation methods. */
    public synchronized JsonObject state() {
        compaction.context(events, protectedContext(activeTaskId));
        JsonObject result = new JsonObject();
        result.addProperty("sessionId", sessionId.toString()); result.addProperty("activeTaskId", activeTaskId);
        result.add("tasks", taskArray()); result.add("notes", noteArray());
        result.add("compaction", compaction.status()); result.add("summary", compaction.summary());
        JsonObject storage = new JsonObject();
        storage.addProperty("persistent", store != null); storage.addProperty("state", storageState);
        storage.addProperty("recovery", recovery); storage.addProperty("revision", revision); storage.addProperty("savedRevision", savedRevision);
        storage.addProperty("dirty", revision > savedRevision); storage.addProperty("lastSavedAt", lastSavedAt);
        storage.addProperty("writeBlocked", writeBlocked); storage.addProperty("maxArchiveBytes", AISessionStore.MAX_FILE_BYTES);
        result.add("storage", storage);
        result.addProperty("eventCount", events.size()); result.addProperty("eventSequence", sequence);
        result.addProperty("maxTasks", MAX_TASKS); result.addProperty("maxChecklistSteps", MAX_CHECKLIST_STEPS);
        result.addProperty("maxPendingMessages", MAX_PENDING_MESSAGES);
        return result;
    }

    public CompletableFuture<Boolean> flushAsync() {
        synchronized (this) {
            if (pendingSave != null) { pendingSave.cancel(false); pendingSave = null; }
        }
        return CompletableFuture.supplyAsync(this::saveNow, WRITER);
    }

    public CompletableFuture<Boolean> closeAsync() {
        synchronized (this) { closed = true; }
        return flushAsync();
    }

    @Override public void close() { closeAsync(); }

    private synchronized void changed() {
        revision++;
        if (store == null || writeBlocked) return;
        storageState = "pending";
        if (pendingSave == null && !closed) pendingSave = WRITER.schedule(this::saveNow, 300, TimeUnit.MILLISECONDS);
    }

    private boolean saveNow() {
        JsonObject snapshot;
        long savingRevision;
        boolean clearBackup;
        synchronized (this) {
            pendingSave = null;
            if (store == null) { savedRevision = revision; return true; }
            if (writeBlocked) return false;
            if (savedRevision >= revision) return true;
            snapshot = archive(); savingRevision = revision; clearBackup = resetBackup;
        }
        boolean saved = store.save(snapshot, clearBackup);
        synchronized (this) {
            if (saved) {
                savedRevision = savingRevision; lastSavedAt = System.currentTimeMillis();
                if (revision == savingRevision) resetBackup = false;
            }
            storageState = saved ? revision == savingRevision ? "saved" : "pending" : "io_error";
            if (saved && revision > savingRevision && !closed && pendingSave == null) {
                pendingSave = WRITER.schedule(this::saveNow, 300, TimeUnit.MILLISECONDS);
            }
        }
        return saved;
    }

    private void observeEvent(JsonObject event) {
        String id = AIMemorySanitizer.string(event, "taskId", ""), kind = AIMemorySanitizer.string(event, "kind", "");
        String role = AIMemorySanitizer.string(event, "role", ""), text = AIMemorySanitizer.string(event, "text", "");
        if (role.equals("user") && kind.equals("goal") && !tasks.containsKey(id)) beginTask(id, text, List.of());
        Task task = tasks.get(id);
        if (task == null) return;
        if (role.equals("user") && kind.equals("message")) {
            // Classification belongs to the planner; a separate new task must not accidentally become persistent guidance.
            task.userMessages.addLast(sanitizer.text(text, 2000)); trim(task.userMessages, MAX_RECENT_USER_MESSAGES);
        } else if (kind.equals("decision")) {
            JsonObject details = event.has("details") ? event.getAsJsonObject("details") : new JsonObject();
            task.publicSummary = sanitizer.text(AIMemorySanitizer.string(details, "summary", text), 2000);
            task.publicDecision = sanitizer.text(AIMemorySanitizer.string(details, "decision", ""), 2000);
        } else if (kind.equals("action")) task.lastAction = sanitizer.text(text, 600);
        else if (List.of("result", "research", "error").contains(kind)) {
            task.recentResults.addLast(sanitizer.text(text, 500)); trim(task.recentResults, MAX_RECENT_RESULTS);
        }
        task.updatedAt = System.currentTimeMillis();
    }

    private JsonObject protectedContext(String taskId) {
        JsonObject result = new JsonObject();
        result.add("notes", noteArray());
        Task task = tasks.get(taskId);
        if (task != null) result.add("currentTask", task.json(true));
        JsonArray others = new JsonArray();
        for (Task other : tasks.values()) {
            if (other == task || TERMINAL.contains(other.state)) continue;
            JsonObject entry = new JsonObject();
            entry.addProperty("id", other.id); entry.addProperty("goal", other.goal);
            entry.addProperty("state", other.state); entry.addProperty("resumeRequired", other.resumeRequired);
            others.add(entry);
        }
        result.add("otherUnfinishedTasks", others);
        return result;
    }

    private JsonObject archive() {
        JsonObject root = new JsonObject();
        root.addProperty("version", 1); root.addProperty("sessionId", sessionId.toString());
        root.addProperty("sequence", sequence); root.addProperty("activeTaskId", activeTaskId);
        root.add("tasks", taskArray()); root.add("notes", noteArray());
        root.add("events", conversation()); root.add("compaction", compaction.save());
        return root;
    }

    private void restore(JsonObject root, boolean afterRestart) {
        if (AIMemorySanitizer.number(root, "version", -1) != 1 || !sessionId.toString().equals(AIMemorySanitizer.string(root, "sessionId", ""))) {
            throw new IllegalArgumentException("Unsupported session archive");
        }
        JsonArray savedTasks = root.getAsJsonArray("tasks"), savedNotes = root.getAsJsonArray("notes"), savedEvents = root.getAsJsonArray("events");
        if (savedTasks.size() > MAX_TASKS || savedNotes.size() > MAX_NOTES || savedEvents.size() > MAX_MESSAGES) {
            throw new IllegalArgumentException("Oversized session collection");
        }
        Map<String, Task> restoredTasks = new LinkedHashMap<>();
        for (var entry : savedTasks) {
            Task task = readTask(entry.getAsJsonObject(), afterRestart);
            if (restoredTasks.put(task.id, task) != null) throw new IllegalArgumentException("Duplicate task");
        }
        Map<String, String> restoredNotes = new LinkedHashMap<>();
        for (var entry : savedNotes) {
            JsonObject note = entry.getAsJsonObject();
            String id = AIMemorySanitizer.string(note, "id", "");
            if (!sanitizer.validId(id) || restoredNotes.containsKey(id)) throw new IllegalArgumentException("Invalid note");
            restoredNotes.put(id, sanitizer.text(AIMemorySanitizer.string(note, "text", ""), 1000));
        }
        Deque<JsonObject> restoredEvents = new ArrayDeque<>();
        long lastId = 0;
        for (var entry : savedEvents) {
            JsonObject event = entry.getAsJsonObject();
            long id = AIMemorySanitizer.number(event, "id", 0);
            if (id <= lastId) throw new IllegalArgumentException("Invalid event sequence");
            lastId = id;
            restoredEvents.add(sanitizer.event(id, AIMemorySanitizer.string(event, "role", "system"),
                    AIMemorySanitizer.string(event, "kind", "message"), AIMemorySanitizer.string(event, "taskId", ""),
                    AIMemorySanitizer.string(event, "text", ""), AIMemorySanitizer.number(event, "createdAt", 0),
                    event.has("details") && event.get("details").isJsonObject() ? event.getAsJsonObject("details") : null));
        }
        long restoredSequence = AIMemorySanitizer.number(root, "sequence", -1);
        if (restoredSequence < lastId || restoredSequence < 0 || restoredSequence > 9_007_199_254_740_991L) {
            throw new IllegalArgumentException("Invalid session sequence");
        }
        AIContextCompaction restoredCompaction = AIContextCompaction.restore(root.getAsJsonObject("compaction"), sanitizer);
        if (AIMemorySanitizer.number(restoredCompaction.summary(), "compactedThrough", 0) > restoredSequence) {
            throw new IllegalArgumentException("Invalid compression position");
        }
        String restoredActive = AIMemorySanitizer.string(root, "activeTaskId", "");
        tasks = restoredTasks; notes = restoredNotes; events = restoredEvents; sequence = restoredSequence; compaction = restoredCompaction;
        activeTaskId = tasks.containsKey(restoredActive) ? restoredActive : "";
    }

    private Task readTask(JsonObject root, boolean afterRestart) {
        String id = AIMemorySanitizer.string(root, "id", "");
        if (!sanitizer.validId(id)) throw new IllegalArgumentException("Invalid task ID");
        Task task = new Task(id, sanitizer.text(AIMemorySanitizer.string(root, "goal", ""), 2000));
        String state = AIMemorySanitizer.string(root, "state", "interrupted");
        if (!state.matches("[a-z_]{1,48}")) throw new IllegalArgumentException("Invalid task state");
        task.state = afterRestart && !TERMINAL.contains(state) ? "interrupted" : state;
        task.resumeRequired = afterRestart && !TERMINAL.contains(state)
                || root.has("resumeRequired") && root.get("resumeRequired").getAsBoolean();
        task.stepsExecuted = Math.toIntExact(AIMemorySanitizer.number(root, "stepsExecuted", 0));
        task.previousStepsExecuted = AIMemorySanitizer.number(root, "previousStepsExecuted", 0);
        if (task.stepsExecuted < 0 || task.previousStepsExecuted < 0 || task.previousStepsExecuted > 9_007_199_254_740_991L - Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid task progress");
        }
        task.lastAction = sanitizer.text(AIMemorySanitizer.string(root, "lastAction", ""), 600);
        task.publicSummary = sanitizer.text(AIMemorySanitizer.string(root, "publicSummary", ""), 2000);
        task.publicDecision = sanitizer.text(AIMemorySanitizer.string(root, "publicDecision", ""), 2000);
        task.continuedFrom = sanitizer.text(AIMemorySanitizer.string(root, "continuedFrom", ""), 96);
        task.createdAt = Math.max(0, AIMemorySanitizer.number(root, "createdAt", 0));
        task.updatedAt = Math.max(0, AIMemorySanitizer.number(root, "updatedAt", 0));
        task.guidance = readStrings(root.getAsJsonArray("guidance"), MAX_GUIDANCE, 2000);
        task.pendingMessages = readPendingMessages(root);
        if (task.guidance.size() + task.pendingMessages.size() > MAX_GUIDANCE) throw new IllegalArgumentException("Oversized task message collection");
        task.userMessages = new ArrayDeque<>(readStrings(root.getAsJsonArray("recentUserMessages"), MAX_RECENT_USER_MESSAGES, 2000));
        task.recentResults = new ArrayDeque<>(readStrings(root.getAsJsonArray("recentResults"), MAX_RECENT_RESULTS, 500));
        JsonArray checklist = root.getAsJsonArray("checklist");
        if (checklist.size() > MAX_CHECKLIST_STEPS) throw new IllegalArgumentException("Oversized checklist");
        task.checklist.clear();
        for (var entry : checklist) {
            JsonObject step = entry.getAsJsonObject();
            String stepId = AIMemorySanitizer.string(step, "id", "");
            if (!sanitizer.validId(stepId) || task.checklist.containsKey(stepId)) throw new IllegalArgumentException("Invalid checklist step");
            task.checklist.put(stepId, new Step(stepId, sanitizer.text(AIMemorySanitizer.string(step, "text", ""), 280),
                    step.has("completed") && step.get("completed").getAsBoolean(), sanitizer.text(AIMemorySanitizer.string(step, "publicResult", ""), 400)));
        }
        return task;
    }

    private List<PendingMessage> readPendingMessages(JsonObject root) {
        // v1 archives written before pending-message checkpoints are valid and contain no such field.
        if (!root.has("pendingMessages")) return new ArrayList<>();
        if (!root.get("pendingMessages").isJsonArray()) throw new IllegalArgumentException("Invalid pending message collection");
        JsonArray messages = root.getAsJsonArray("pendingMessages");
        if (messages.size() > MAX_PENDING_MESSAGES) throw new IllegalArgumentException("Oversized pending message collection");
        List<PendingMessage> result = new ArrayList<>();
        for (var value : messages) {
            if (!value.isJsonObject()) throw new IllegalArgumentException("Invalid pending message");
            JsonObject message = value.getAsJsonObject();
            String text = AIMemorySanitizer.string(message, "text", null);
            if (!validText(text, 2000, false) || !message.has("autonomous") || !message.get("autonomous").isJsonPrimitive()
                    || !message.get("autonomous").getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("Invalid pending message");
            String clean = sanitizer.text(text, 2000);
            if (clean.isBlank()) throw new IllegalArgumentException("Empty pending message");
            result.add(new PendingMessage(clean, message.get("autonomous").getAsBoolean()));
        }
        return result;
    }

    private List<String> readStrings(JsonArray array, int maxCount, int maxLength) {
        if (array.size() > maxCount) throw new IllegalArgumentException("Oversized memory list");
        List<String> result = new ArrayList<>();
        for (var value : array) {
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("Invalid memory text");
            result.add(sanitizer.text(value.getAsString(), maxLength));
        }
        return result;
    }

    private JsonArray taskArray() {
        JsonArray result = new JsonArray();
        for (Task task : tasks.values()) result.add(task.json(false));
        return result;
    }

    private JsonArray noteArray() {
        JsonArray result = new JsonArray();
        for (var entry : notes.entrySet()) {
            JsonObject note = new JsonObject(); note.addProperty("id", entry.getKey()); note.addProperty("text", entry.getValue()); result.add(note);
        }
        return result;
    }

    private boolean makeTaskRoom() {
        if (tasks.size() < MAX_TASKS) return true;
        for (var iterator = tasks.entrySet().iterator(); iterator.hasNext();) {
            Task task = iterator.next().getValue();
            if (TERMINAL.contains(task.state)) { iterator.remove(); return true; }
        }
        // Never silently evict an unfinished goal to make room for a newer one.
        return false;
    }

    private List<String> cleanStrings(List<String> values, int limit) {
        List<String> result = new ArrayList<>();
        for (String value : values) result.add(sanitizer.text(value, limit));
        return result;
    }

    private static boolean validGuidance(List<String> guidance) {
        return guidance != null && guidance.size() <= MAX_GUIDANCE && guidance.stream().allMatch(value -> validText(value, 2000, false));
    }

    private static boolean validText(String text, int maxLength, boolean emptyAllowed) {
        return text == null ? emptyAllowed : text.length() <= maxLength && (emptyAllowed || !text.isBlank());
    }

    private void touch(Task task) { task.updatedAt = System.currentTimeMillis(); changed(); }
    private static void updateGoal(Task task, String goal) {
        if (task.goal.equals(goal)) return;
        task.goal = goal;
        if (task.checklist.containsKey("goal")) task.checklist.put("goal", new Step("goal", goal.substring(0, Math.min(goal.length(), 280)), false, ""));
    }
    private void ensureOpen() { if (closed) throw new IllegalStateException("Session memory is closed"); }
    private static void trim(Deque<?> deque, int limit) { while (deque.size() > limit) deque.removeFirst(); }
    private static JsonArray strings(Iterable<String> values) { JsonArray result = new JsonArray(); for (String value : values) result.add(value); return result; }

    private static ScheduledThreadPoolExecutor createWriter() {
        ScheduledThreadPoolExecutor writer = new ScheduledThreadPoolExecutor(1, runnable -> {
            Thread thread = new Thread(runnable, "Basalt AI memory writer"); thread.setDaemon(true); return thread;
        });
        writer.setRemoveOnCancelPolicy(true);
        return writer;
    }

    private static final class Step {
        final String id, text, publicResult;
        boolean completed;
        Step(String id, String text, boolean completed, String publicResult) {
            this.id = id; this.text = text; this.completed = completed; this.publicResult = publicResult;
        }
        JsonObject json(boolean forModel) {
            JsonObject result = new JsonObject(); result.addProperty("id", id); result.addProperty("text", text);
            result.addProperty("completed", completed);
            if (!forModel) result.addProperty("publicResult", publicResult);
            return result;
        }
    }

    private static final class Task {
        String id, goal, state = "planning", lastAction = "", publicSummary = "", publicDecision = "", continuedFrom = "";
        List<String> guidance = new ArrayList<>();
        List<PendingMessage> pendingMessages = new ArrayList<>();
        Deque<String> userMessages = new ArrayDeque<>(), recentResults = new ArrayDeque<>();
        final Map<String, Step> checklist = new LinkedHashMap<>();
        int stepsExecuted;
        boolean resumeRequired;
        long previousStepsExecuted, createdAt = System.currentTimeMillis(), updatedAt = createdAt;
        Task(String id, String goal) {
            this.id = id; this.goal = goal;
            checklist.put("goal", new Step("goal", goal.substring(0, Math.min(goal.length(), 280)), false, ""));
        }
        JsonObject json(boolean forModel) {
            JsonObject result = new JsonObject();
            result.addProperty("id", id); result.addProperty("goal", goal); result.addProperty("state", state);
            result.addProperty("resumeRequired", resumeRequired); result.addProperty("stepsExecuted", stepsExecuted);
            result.addProperty("previousStepsExecuted", previousStepsExecuted);
            result.addProperty("totalStepsExecuted", stepsExecuted);
            result.addProperty("currentStepsExecuted", Math.max(0, stepsExecuted - previousStepsExecuted));
            result.addProperty("lastAction", lastAction); result.addProperty("publicSummary", publicSummary); result.addProperty("publicDecision", publicDecision);
            result.add("guidance", strings(guidance)); result.add("recentUserMessages", strings(userMessages)); result.add("recentResults", strings(recentResults));
            JsonArray pending = new JsonArray();
            for (PendingMessage message : pendingMessages) {
                JsonObject entry = new JsonObject(); entry.addProperty("text", message.text()); entry.addProperty("autonomous", message.autonomous()); pending.add(entry);
            }
            result.add("pendingMessages", pending);
            JsonArray steps = new JsonArray(); int completed = 0;
            for (Step step : checklist.values()) { steps.add(step.json(forModel)); if (step.completed) completed++; }
            result.add("checklist", steps); result.addProperty("completedSteps", completed); result.addProperty("pendingSteps", checklist.size() - completed);
            if (!forModel) {
                result.addProperty("continuedFrom", continuedFrom); result.addProperty("createdAt", createdAt); result.addProperty("updatedAt", updatedAt);
            }
            return result;
        }
    }
}
