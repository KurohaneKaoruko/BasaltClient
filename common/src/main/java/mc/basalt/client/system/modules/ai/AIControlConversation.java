package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayDeque;
import java.util.Deque;

/** Bounded, in-memory conversation containing only public messages and execution events. */
final class AIControlConversation {
    private static final int MAX_MESSAGES = 200;
    private final Deque<JsonObject> messages = new ArrayDeque<>();
    private long sequence;

    synchronized void add(String role, String kind, String taskId, String text, JsonObject details) {
        JsonObject entry = new JsonObject();
        entry.addProperty("id", ++sequence);
        entry.addProperty("role", role);
        entry.addProperty("kind", kind);
        entry.addProperty("taskId", taskId == null ? "" : taskId);
        entry.addProperty("text", limit(text, 4000));
        entry.addProperty("createdAt", System.currentTimeMillis());
        if (details != null) entry.add("details", details.deepCopy());
        messages.addLast(entry);
        while (messages.size() > MAX_MESSAGES) messages.removeFirst();
    }

    synchronized JsonArray snapshot() {
        JsonArray result = new JsonArray();
        for (JsonObject entry : messages) result.add(entry.deepCopy());
        return result;
    }

    synchronized String modelContext() {
        JsonArray result = new JsonArray();
        int skip = Math.max(0, messages.size() - 24);
        for (JsonObject entry : messages) {
            if (skip-- > 0) continue;
            JsonObject compact = new JsonObject();
            compact.add("role", entry.get("role"));
            compact.add("kind", entry.get("kind"));
            compact.add("taskId", entry.get("taskId"));
            compact.addProperty("text", limit(entry.get("text").getAsString(), 1500));
            result.add(compact);
        }
        return result.toString();
    }

    private static String limit(String text, int length) {
        if (text == null) return "";
        return text.length() <= length ? text : text.substring(0, length);
    }
}
