package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import java.util.function.Function;

/** Small, single-writer JSON store. Neither exception messages nor file contents are logged. */
final class AISessionStore {
    static final int MAX_FILE_BYTES = 16 * 1024 * 1024;
    static final int MAX_FILE_LINES = 8192;
    static final String FILE_NAME = "memory.json";
    static final String BACKUP_NAME = "memory.previous.json";
    private final Path directory;
    private String previousGood;

    AISessionStore(Path directory) { this.directory = directory; }

    String load(Function<JsonObject, JsonObject> restoreAndNormalize) {
        boolean damaged = false;
        for (String name : new String[]{FILE_NAME, BACKUP_NAME}) {
            Path file = directory.resolve(name);
            if (!Files.exists(file)) continue;
            try {
                String text = read(file);
                validateShape(text);
                JsonObject root = JsonParser.parseString(text).getAsJsonObject();
                previousGood = restoreAndNormalize.apply(root).toString();
                return name.equals(BACKUP_NAME) ? "recovered_backup" : "loaded";
            } catch (RuntimeException invalid) {
                damaged = true;
                if (!preserveDamaged(file)) return "recovery_blocked";
            } catch (IOException unavailable) {
                return "io_error";
            }
        }
        return damaged ? "corrupt_retained" : "new";
    }

    boolean save(JsonObject root, boolean resetBackup) {
        String text = root.toString();
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_FILE_BYTES) return false;
        try {
            Files.createDirectories(directory);
            if (resetBackup || previousGood == null) atomicWrite(directory.resolve(BACKUP_NAME), bytes);
            else atomicWrite(directory.resolve(BACKUP_NAME), previousGood.getBytes(StandardCharsets.UTF_8));
            atomicWrite(directory.resolve(FILE_NAME), bytes);
            previousGood = text;
            return true;
        } catch (IOException failure) {
            // Atomic move is required. If the filesystem cannot provide it, keep the old archive intact.
            return false;
        }
    }

    private static void atomicWrite(Path destination, byte[] bytes) throws IOException {
        Path temporary = destination.resolveSibling(".memory-" + UUID.randomUUID() + ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
            replaceWithRetry(temporary, destination);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void replaceWithRetry(Path temporary, Path destination) throws IOException {
        for (int attempt = 0; ; attempt++) {
            try {
                Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (AtomicMoveNotSupportedException unsupported) {
                throw unsupported;
            } catch (IOException failure) {
                if (attempt >= 5) throw failure;
                // Windows readers/indexers can briefly deny replacement; this runs only on the background writer.
                try { Thread.sleep(5L << attempt); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Session save interrupted");
                }
            }
        }
    }

    private boolean preserveDamaged(Path file) {
        try {
            Path retained = file.resolveSibling(file.getFileName() + ".corrupt-" + System.currentTimeMillis() + "-" + UUID.randomUUID());
            Files.move(file, retained, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException failure) { return false; }
    }

    private static String read(Path file) throws IOException {
        // readNBytes also enforces the limit if the file changes after its size was checked.
        if (Files.size(file) > MAX_FILE_BYTES) throw new IllegalArgumentException("Oversized session archive");
        try (InputStream stream = Files.newInputStream(file)) {
            byte[] bytes = stream.readNBytes(MAX_FILE_BYTES + 1);
            if (bytes.length > MAX_FILE_BYTES) throw new IllegalArgumentException("Oversized session archive");
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    private static void validateShape(String text) {
        int depth = 0, lines = 1;
        boolean quoted = false, escaped = false;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if ((character == '\n' || character == '\r') && ++lines > MAX_FILE_LINES) throw new IllegalArgumentException("Too many archive lines");
            if (quoted) {
                if (escaped) escaped = false;
                else if (character == '\\') escaped = true;
                else if (character == '"') quoted = false;
            } else if (character == '"') quoted = true;
            else if (character == '{' || character == '[') {
                if (++depth > 16) throw new IllegalArgumentException("Archive nesting is too deep");
            } else if ((character == '}' || character == ']') && --depth < 0) {
                throw new IllegalArgumentException("Invalid archive nesting");
            }
        }
        if (depth != 0 || quoted) throw new IllegalArgumentException("Incomplete session archive");
    }
}
