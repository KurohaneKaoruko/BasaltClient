package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** Bounded Responses SSE reader. Deltas are never used as a completed model response. */
final class AIControlResponsesStream {
    static final int MAX_STREAM_BYTES = 1024 * 1024;
    private final InputStream input;
    private int bytesRead;
    private boolean skipLf;

    private AIControlResponsesStream(InputStream input) {
        this.input = new BufferedInputStream(input);
    }

    static JsonObject read(InputStream input, int maxResponseBytes) throws IOException {
        AIControlResponsesStream reader = new AIControlResponsesStream(input);
        String event = "";
        StringBuilder data = new StringBuilder();
        boolean hasData = false;
        boolean firstLine = true;
        String line;
        while ((line = reader.line()) != null) {
            if (firstLine && line.startsWith("\uFEFF")) line = line.substring(1);
            firstLine = false;
            if (line.isEmpty()) {
                if (hasData) {
                    JsonObject completed = event(event, data.toString(), maxResponseBytes);
                    if (completed != null) return completed;
                }
                event = "";
                data.setLength(0);
                hasData = false;
                continue;
            }
            if (line.charAt(0) == ':') continue;
            int colon = line.indexOf(':');
            String field = colon < 0 ? line : line.substring(0, colon);
            String value = colon < 0 ? "" : line.substring(colon + 1);
            if (value.startsWith(" ")) value = value.substring(1);
            if ("event".equals(field)) event = value;
            if ("data".equals(field)) {
                if (hasData) data.append('\n');
                data.append(value);
                hasData = true;
            }
        }
        // SSE dispatch requires a blank line; an unterminated final event is not completion.
        throw new InvalidStreamException("Responses SSE 流已断开或缺少 response.completed 完成事件。");
    }

    private static JsonObject event(String name, String data, int maxResponseBytes) throws IOException {
        if ((name.isEmpty() || "message".equals(name)) && "[DONE]".equals(data)) return null;
        JsonObject payload;
        try {
            // JsonParser alone accepts some non-JSON syntax in older Gson versions.
            try (JsonReader json = new JsonReader(new StringReader(data))) {
                json.setLenient(false);
                json.skipValue();
                if (json.peek() != JsonToken.END_DOCUMENT) throw new IOException("Trailing JSON");
            }
            payload = JsonParser.parseString(data).getAsJsonObject();
        } catch (IOException | RuntimeException malformed) {
            throw new InvalidStreamException("Responses SSE 事件不是有效的 JSON 对象。");
        }
        JsonElement typeField = payload.get("type");
        String type = string(typeField);
        if (typeField != null && (type == null || type.isBlank())) {
            throw new InvalidStreamException("Responses SSE 事件 type 字段的类型或结构无效。");
        }
        boolean named = !name.isEmpty() && !"message".equals(name);
        if (named && type != null && !name.equals(type)) {
            throw new InvalidStreamException("Responses SSE 的 event 与 type 字段不一致。");
        }
        String effectiveType = named ? name : type;
        if (effectiveType == null) throw new InvalidStreamException("Responses SSE 事件缺少 type 字段。");
        switch (effectiveType) {
            case "response.failed", "response.error", "error" ->
                    throw new InvalidStreamException("Responses SSE 服务报告请求失败（response.failed/error）。");
            case "response.incomplete" ->
                    throw new InvalidStreamException("Responses SSE 响应未完成或输出被截断（response.incomplete）。");
            case "response.refusal.delta", "response.refusal.done" ->
                    throw new InvalidStreamException("模型拒绝了请求。");
            case "response.output_text.delta" -> {
                if (string(payload.get("delta")) == null) {
                    throw new InvalidStreamException("Responses SSE delta 字段必须是文本。");
                }
            }
            case "response.completed" -> {
                // Bound both the wire event and the actual response, without counting earlier
                // delta/output_item copies against the final 32 KiB response budget.
                if (data.getBytes(StandardCharsets.UTF_8).length > maxResponseBytes + 1024) {
                    throw new InvalidStreamException("Responses SSE 完成事件超出响应大小限制。");
                }
                JsonElement responseField = payload.get("response");
                if (responseField == null || !responseField.isJsonObject()) {
                    throw new InvalidStreamException("Responses SSE 完成事件缺少 response 对象。");
                }
                JsonObject response = responseField.getAsJsonObject();
                if (response.toString().getBytes(StandardCharsets.UTF_8).length > maxResponseBytes) {
                    throw new InvalidStreamException("Responses SSE 最终响应超出大小限制。");
                }
                if (!"completed".equals(string(response.get("status")))) {
                    throw new InvalidStreamException("Responses SSE 完成事件中的 response.status 不是 completed。");
                }
                if (response.has("error") && !response.get("error").isJsonNull()) {
                    throw new InvalidStreamException("Responses SSE 完成事件中包含服务错误。");
                }
                return response;
            }
            default -> { /* Other well-formed events are progress only. */ }
        }
        return null;
    }

    private String line() throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        while (true) {
            int next = input.read();
            if (next == -1) return line.size() == 0 ? null : decode(line.toByteArray());
            if (++bytesRead > MAX_STREAM_BYTES) throw new InvalidStreamException("Responses SSE 流超出总大小限制。");
            if (skipLf) {
                skipLf = false;
                if (next == '\n') continue;
            }
            if (next == '\r' || next == '\n') {
                skipLf = next == '\r';
                return decode(line.toByteArray());
            }
            line.write(next);
        }
    }

    private static String decode(byte[] bytes) throws IOException {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException malformed) {
            throw new InvalidStreamException("Responses SSE 流包含无效的 UTF-8 文本。");
        }
    }

    private static String string(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : null;
    }

    static final class InvalidStreamException extends IOException {
        private InvalidStreamException(String message) { super(message); }
    }
}
