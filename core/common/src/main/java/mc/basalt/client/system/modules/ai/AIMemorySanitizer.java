package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Allowlisted public data only. Registered credentials live in RAM and are never serialized. */
final class AIMemorySanitizer {
    private static final String REDACTED = "[redacted]";
    private static final Pattern AUTH = Pattern.compile("(?i)\\b(?:Bearer|Basic)\\s+[A-Za-z0-9._~+/=-]+");
    private static final Pattern URL_CREDENTIAL = Pattern.compile("(?i)(https?://)[^/@\\s]+:[^/@\\s]+@");
    private static final Pattern ASSIGNMENT = Pattern.compile(
            "(?i)[\\\"']?\\b(api[ _-]?key|access[ _-]?token|refresh[ _-]?token|id[ _-]?token|session[ _-]?token|"
                    + "client[ _-]?secret|account[ _-]?token|password|authorization|credential|secret|token)[\\\"']?\\s*(?:[:=]|\\bis\\b)\\s*"
                    + "(?:\\\"(?:\\\\.|[^\\\"\\\\])*\\\"|'(?:\\\\.|[^'\\\\])*'|[^\\s,;}&]+)");
    private static final Pattern KEY = Pattern.compile("\\b(?:sk-(?:proj-|ant-api\\d+-)?[A-Za-z0-9_-]{8,}|"
            + "gh[pousr]_[A-Za-z0-9_]{16,}|github_pat_[A-Za-z0-9_]{16,}|"
            + "eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}(?:\\.[A-Za-z0-9_-]*)?)");
    private static final Set<String> ACTION_TEXT = Set.of("type", "itemId", "recipeId", "state", "result");
    private static final Set<String> ACTION_NUMBERS = Set.of("index", "forward", "strafe", "ticks", "yawDelta",
            "pitchDelta", "targetX", "targetY", "targetZ", "entityId", "sourceSlot", "targetSlot");
    private final List<String> secrets = new ArrayList<>();

    void registerSecret(char[] value) {
        if (value == null || value.length == 0) return;
        String secret = new String(value);
        if (secret.isBlank() || secrets.contains(secret)) return;
        if (secrets.size() >= 256 || secret.length() > 16_384) {
            throw new IllegalArgumentException("Too many or oversized protected credentials");
        }
        secrets.add(secret);
        // Replace longer overlapping credentials first.
        secrets.sort((left, right) -> Integer.compare(right.length(), left.length()));
    }

    String text(String input, int maxCharacters) {
        if (input == null) return "";
        String value = input;
        for (String secret : secrets) value = value.replace(secret, REDACTED);
        value = AUTH.matcher(value).replaceAll(REDACTED);
        value = URL_CREDENTIAL.matcher(value).replaceAll("$1" + REDACTED + "@");
        value = ASSIGNMENT.matcher(value).replaceAll("$1=" + REDACTED);
        value = KEY.matcher(value).replaceAll(REDACTED);
        StringBuilder result = new StringBuilder(Math.min(value.length(), maxCharacters));
        int lines = 1;
        for (int index = 0; index < value.length() && result.length() < maxCharacters; index++) {
            char character = value.charAt(index);
            if (character == '\r') continue;
            if (character == '\n') {
                if (++lines <= 32) result.append('\n');
                else result.append(' ');
            } else if (character == '\t') result.append(' ');
            else if (!Character.isISOControl(character)) result.append(character);
        }
        if (!result.isEmpty() && Character.isHighSurrogate(result.charAt(result.length() - 1))) {
            result.setLength(result.length() - 1);
        }
        return result.toString();
    }

    boolean validId(String id) {
        return id != null && id.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,95}") && id.equals(text(id, 96));
    }

    JsonObject event(long id, String role, String kind, String taskId, String text, long createdAt, JsonObject details) {
        JsonObject event = new JsonObject();
        event.addProperty("id", id);
        event.addProperty("role", Set.of("user", "assistant", "system", "tool").contains(role == null ? "" : role) ? role : "system");
        event.addProperty("kind", kind != null && kind.matches("[a-z_]{1,48}") ? kind : "message");
        event.addProperty("taskId", validId(taskId) ? taskId : "");
        event.addProperty("text", text(text, 4000));
        event.addProperty("createdAt", Math.max(0, createdAt));
        JsonObject publicDetails = details(details);
        if (publicDetails.size() != 0) event.add("details", publicDetails);
        return event;
    }

    private JsonObject details(JsonObject source) {
        JsonObject result = new JsonObject();
        if (source == null) return result;
        for (String field : List.of("summary", "decision", "publicSummary", "result", "state", "execution")) {
            JsonElement value = source.get(field);
            if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                result.addProperty(field, text(value.getAsString(), field.equals("summary") || field.equals("decision") ? 2000 : 600));
            }
        }
        if (source.has("action") && source.get("action").isJsonObject()) {
            result.add("action", action(source.getAsJsonObject("action")));
        } else if (source.has("type")) {
            JsonObject action = action(source);
            for (var entry : action.entrySet()) result.add(entry.getKey(), entry.getValue());
        }
        JsonElement steps = source.get("steps");
        if (steps != null && steps.isJsonPrimitive() && steps.getAsJsonPrimitive().isNumber()) {
            result.addProperty("steps", Math.max(0, Math.min(1_000_000, steps.getAsInt())));
        }
        return result;
    }

    private JsonObject action(JsonObject source) {
        JsonObject result = new JsonObject();
        for (var entry : source.entrySet()) {
            JsonElement value = entry.getValue();
            if (!value.isJsonPrimitive()) continue;
            if (ACTION_TEXT.contains(entry.getKey()) && value.getAsJsonPrimitive().isString()) {
                result.addProperty(entry.getKey(), text(value.getAsString(), 240));
            } else if (ACTION_NUMBERS.contains(entry.getKey()) && value.getAsJsonPrimitive().isNumber()) {
                double number = value.getAsDouble();
                if (Double.isFinite(number) && Math.abs(number) <= 30_000_000) result.addProperty(entry.getKey(), number);
            }
        }
        return result;
    }

    static String string(JsonObject object, String key, String fallback) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : fallback;
    }

    static long number(JsonObject object, String key, long fallback) {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return fallback;
        try { return value.getAsBigDecimal().longValueExact(); }
        catch (NumberFormatException | ArithmeticException invalid) { return fallback; }
    }
}
