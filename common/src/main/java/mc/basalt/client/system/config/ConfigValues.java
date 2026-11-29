package mc.basalt.client.system.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** 严格读取 JSON 类型，避免字符串、null 和非有限数值混入运行状态。 */
final class ConfigValues {
    private ConfigValues() {
    }

    static JsonObject object(JsonElement value) {
        if (value == null || !value.isJsonObject()) {
            throw new IllegalArgumentException("Expected an object");
        }
        return value.getAsJsonObject();
    }

    static boolean bool(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException("Expected a boolean");
        }
        return value.getAsBoolean();
    }

    static String string(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("Expected a string");
        }
        return value.getAsString();
    }

    static double number(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()
                || !Double.isFinite(value.getAsDouble())) {
            throw new IllegalArgumentException("Expected a finite number");
        }
        return value.getAsDouble();
    }

    static int integer(JsonElement value) {
        number(value);
        try {
            return value.getAsBigDecimal().intValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Expected a 32-bit integer", e);
        }
    }
}
