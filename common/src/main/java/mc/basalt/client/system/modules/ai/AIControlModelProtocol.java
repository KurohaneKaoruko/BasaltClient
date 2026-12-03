package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;

/** Wire formats for the model API; planning and action validation stay in the service. */
enum AIControlModelProtocol {
    CHAT_COMPLETIONS("chat_completions", "Chat Completions", "/chat/completions"),
    RESPONSES("responses", "OpenAI Responses", "/responses"),
    ANTHROPIC_MESSAGES("anthropic_messages", "Anthropic Messages", "/messages");

    final String id;
    final String label;
    private final String suffix;

    AIControlModelProtocol(String id, String label, String suffix) {
        this.id = id;
        this.label = label;
        this.suffix = suffix;
    }

    static AIControlModelProtocol parse(String value) {
        if (value != null) for (AIControlModelProtocol protocol : values()) if (protocol.id.equals(value)) return protocol;
        throw new IllegalArgumentException("Unknown model API protocol");
    }

    static String baseEndpoint(String endpoint) {
        String normalized = trimEndpoint(endpoint);
        for (AIControlModelProtocol protocol : values()) {
            if (normalized.endsWith(protocol.suffix)) {
                return normalized.substring(0, normalized.length() - protocol.suffix.length());
            }
        }
        return normalized;
    }

    String endpoint(String endpoint) {
        return baseEndpoint(endpoint) + suffix;
    }

    JsonObject request(String model, JsonArray messages, JsonObject schema) {
        JsonObject request = new JsonObject();
        request.addProperty("model", model);
        if (this == CHAT_COMPLETIONS) {
            request.add("messages", messages);
            request.add("response_format", schema);
            return request;
        }
        if (this == ANTHROPIC_MESSAGES) return anthropicRequest(model, messages, schema);
        JsonArray input = new JsonArray();
        StringBuilder instructions = new StringBuilder();
        for (JsonElement entry : messages) {
            JsonObject message = entry.getAsJsonObject();
            String content = message.get("content").getAsString();
            if ("system".equals(message.get("role").getAsString())) {
                if (instructions.length() > 0) instructions.append('\n');
                instructions.append(content);
            } else {
                JsonObject text = new JsonObject();
                text.addProperty("type", "input_text");
                text.addProperty("text", content);
                JsonArray parts = new JsonArray();
                parts.add(text);
                JsonObject item = new JsonObject();
                item.add("role", message.get("role"));
                item.add("content", parts);
                input.add(item);
            }
        }
        if (instructions.length() > 0) request.addProperty("instructions", instructions.toString());
        request.add("input", input);
        request.addProperty("store", false);
        JsonObject format = schema.getAsJsonObject("json_schema").deepCopy();
        format.addProperty("type", "json_schema");
        JsonObject text = new JsonObject();
        text.add("format", format);
        request.add("text", text);
        return request;
    }

    String content(JsonObject envelope) throws IOException {
        if (this == CHAT_COMPLETIONS) {
            JsonArray choices = envelope.getAsJsonArray("choices");
            if (choices == null || choices.isEmpty()) throw new IOException("响应缺少 choices，结构不符合 Chat Completions 协议。");
            JsonObject choice = choices.get(0).getAsJsonObject();
            String reason = string(choice.get("finish_reason"));
            if ("length".equals(reason)) throw new IOException("模型输出被截断（finish_reason=length）。");
            if ("content_filter".equals(reason)) throw new IOException("模型输出被内容过滤器阻止。");
            JsonObject message = choice.getAsJsonObject("message");
            if (message != null && string(message.get("refusal")) != null) throw new IOException("模型拒绝了请求。");
            String content = message == null ? null : string(message.get("content"));
            if (content == null || content.isBlank()) throw new IOException("响应缺少 choices[0].message.content 文本。");
            return content;
        }
        if (this == ANTHROPIC_MESSAGES) return anthropicContent(envelope);
        String status = string(envelope.get("status"));
        if (envelope.has("status") && status == null) throw new IOException("Responses status 字段必须是文本。");
        if (status != null && !"completed".equals(status)) throw new IOException("Responses 响应未完成；请检查输出上限或服务商状态。");
        if (envelope.has("error") && !envelope.get("error").isJsonNull()) throw new IOException("Responses 服务报告请求失败。");
        if (envelope.has("incomplete_details") && !envelope.get("incomplete_details").isJsonNull()) {
            throw new IOException("Responses 响应未完成或输出被截断。");
        }
        JsonArray output = envelope.getAsJsonArray("output");
        if (output == null) throw new IOException("响应缺少 output，结构不符合 Responses 协议。");
        StringBuilder content = new StringBuilder();
        for (JsonElement entry : output) {
            JsonObject item = entry.getAsJsonObject();
            String itemType = requiredString(item, "type");
            if (item.has("status") && !"completed".equals(requiredString(item, "status"))) {
                throw new IOException("Responses output 项未完成或输出被截断。");
            }
            if (!"message".equals(itemType)) continue;
            if (!"assistant".equals(requiredString(item, "role"))) continue;
            JsonArray parts = item.getAsJsonArray("content");
            if (parts == null) throw new IOException("Responses message 缺少 content 数组。");
            for (JsonElement part : parts) {
                JsonObject text = part.getAsJsonObject();
                String partType = requiredString(text, "type");
                if ("refusal".equals(partType)) throw new IOException("模型拒绝了请求。");
                if ("output_text".equals(partType)) {
                    content.append(requiredString(text, "text"));
                }
            }
        }
        if (content.toString().isBlank()) throw new IOException("响应缺少 output 中的 assistant/output_text 文本。");
        return content.toString();
    }

    private static String requiredString(JsonObject object, String field) throws IOException {
        String value = string(object.get(field));
        if (value == null) throw new IOException("Responses 响应字段缺失或类型无效。");
        return value;
    }

    private static String string(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : null;
    }

    private static JsonObject anthropicRequest(String model, JsonArray messages, JsonObject schema) {
        JsonObject request = new JsonObject();
        request.addProperty("model", model);
        request.addProperty("max_tokens", 8192);
        JsonArray turns = new JsonArray();
        StringBuilder system = new StringBuilder();
        for (JsonElement entry : messages) {
            JsonObject message = entry.getAsJsonObject();
            String content = message.get("content").getAsString();
            if ("system".equals(message.get("role").getAsString())) {
                if (system.length() > 0) system.append('\n');
                system.append(content);
            } else {
                JsonObject turn = new JsonObject();
                turn.add("role", message.get("role"));
                turn.addProperty("content", content);
                turns.add(turn);
            }
        }
        if (system.length() > 0) request.addProperty("system", system.toString());
        request.add("messages", turns);
        JsonObject outputFormat = schema.getAsJsonObject("json_schema");
        JsonObject format = new JsonObject();
        format.addProperty("type", "json_schema");
        JsonObject structuredSchema = outputFormat.getAsJsonObject("schema").deepCopy();
        removeUnsupportedSchemaConstraints(structuredSchema);
        format.add("schema", structuredSchema);
        JsonObject outputConfig = new JsonObject();
        outputConfig.add("format", format);
        request.add("output_config", outputConfig);
        return request;
    }

    /** Anthropic's structured-output subset does not support maxItems; response validation enforces limits locally. */
    private static void removeUnsupportedSchemaConstraints(JsonElement schema) {
        if (schema.isJsonObject()) {
            JsonObject object = schema.getAsJsonObject();
            object.remove("maxItems");
            for (JsonElement value : object.asMap().values()) removeUnsupportedSchemaConstraints(value);
        } else if (schema.isJsonArray()) {
            for (JsonElement value : schema.getAsJsonArray()) removeUnsupportedSchemaConstraints(value);
        }
    }

    private static String anthropicContent(JsonObject envelope) throws IOException {
        String stopReason = string(envelope.get("stop_reason"));
        if ("refusal".equals(stopReason)) throw new IOException("模型拒绝了请求。");
        if ("max_tokens".equals(stopReason)) throw new IOException("模型输出被截断（stop_reason=max_tokens）。");
        if (!"end_turn".equals(stopReason) && !"stop_sequence".equals(stopReason)) {
            throw new IOException("Anthropic 响应未正常结束，或缺少 stop_reason 完成状态。");
        }
        JsonArray content = envelope.getAsJsonArray("content");
        if (content == null) throw new IOException("响应缺少 content，结构不符合 Anthropic Messages 协议。");
        StringBuilder text = new StringBuilder();
        for (JsonElement entry : content) {
            JsonObject block = entry.getAsJsonObject();
            if ("text".equals(string(block.get("type")))) {
                String value = string(block.get("text"));
                if (value != null) text.append(value);
            }
        }
        if (text.toString().isBlank()) throw new IOException("响应缺少 Anthropic content 中的 text 文本。");
        return text.toString();
    }

    private static String trimEndpoint(String endpoint) {
        int end = endpoint.length();
        while (end > 0 && endpoint.charAt(end - 1) == '/') end--;
        return endpoint.substring(0, end);
    }
}
