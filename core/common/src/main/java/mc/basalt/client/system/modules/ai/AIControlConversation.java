package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/** Bounded public conversation backed by structured task memory and optional session persistence. */
final class AIControlConversation {
    private AISessionMemory memory;

    AIControlConversation() { this(AISessionMemory.inMemory()); }

    AIControlConversation(AISessionMemory memory) { this.memory = java.util.Objects.requireNonNull(memory); }

    /** Bind once before accepting tasks; restored checkpoints remain inert until an explicit continuation. */
    synchronized void bindMemory(AISessionMemory memory) {
        java.util.Objects.requireNonNull(memory);
        if (this.memory == memory) return;
        if (!this.memory.conversation().isEmpty() || !this.memory.state().getAsJsonArray("tasks").isEmpty()) {
            throw new IllegalStateException("Bind persistent memory before adding conversation events or tasks");
        }
        this.memory = memory;
    }

    synchronized AISessionMemory memory() { return memory; }

    synchronized void add(String role, String kind, String taskId, String text, JsonObject details) {
        memory.addEvent(role, kind, taskId, text, details);
    }

    synchronized JsonArray snapshot() {
        return memory.conversation();
    }

    synchronized String modelContext() {
        return memory.modelContext();
    }

    synchronized String modelContext(String taskId) { return memory.modelContext(taskId); }

    synchronized void recordModelTurn() { memory.recordModelTurn(); }

    synchronized JsonObject memoryState() { return memory.state(); }
}
