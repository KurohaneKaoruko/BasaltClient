package mc.basalt.client.system.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** UTF-8 JSON 文件读写；完整写入临时文件后才替换原文件。 */
final class JsonFileStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private JsonFileStore() {
    }

    static JsonObject read(Path file) throws IOException {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonElement root = JsonParser.parseReader(reader);
            if (!root.isJsonObject()) {
                throw new IOException("Expected a JSON object in " + file);
            }
            return root.getAsJsonObject();
        } catch (JsonParseException e) {
            throw new IOException("Invalid JSON in " + file, e);
        }
    }

    static void write(Path file, JsonObject json) throws IOException {
        write(file, json, false);
    }

    static void write(Path file, JsonObject json, boolean privateFile) throws IOException {
        Path target = file.toAbsolutePath();
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), target.getFileName() + ".", ".tmp");
        try {
            if (privateFile) AICredentialStore.restrictAccess(temporary);
            try (JsonWriter writer = GSON.newJsonWriter(Files.newBufferedWriter(temporary, StandardCharsets.UTF_8))) {
                // toJson(JsonElement, ...) 会临时放宽数值约束；直接使用 adapter 拒绝 NaN/Infinity。
                GSON.getAdapter(JsonElement.class).write(writer, json);
            }
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
            if (privateFile) AICredentialStore.restrictAccess(target);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
