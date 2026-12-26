package mc.basalt.client.system.config;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Local plaintext credentials, deliberately separate from ordinary config and presets. */
public final class AICredentialStore {
    private final Path file;
    private boolean loaded;
    private boolean savingBlocked;

    public AICredentialStore(Path file) {
        this.file = file;
    }

    public synchronized JsonObject load() {
        loaded = true;
        if (Files.notExists(file)) return new JsonObject();
        try {
            JsonObject json = JsonFileStore.read(file);
            // Validate the envelope without ever including its contents in a diagnostic.
            if (!json.has("keys") || !json.get("keys").isJsonObject()) throw new IOException();
            restrictAccess(file);
            JsonObject keys = new JsonObject();
            boolean invalidEntry = false;
            for (var entry : json.getAsJsonObject("keys").entrySet()) {
                if (!entry.getKey().matches("[0-9a-fA-F-]{36}") || !entry.getValue().isJsonPrimitive()
                        || !entry.getValue().getAsJsonPrimitive().isString() || !validKey(entry.getValue().getAsString())) {
                    invalidEntry = true;
                    continue;
                }
                keys.add(entry.getKey(), entry.getValue());
            }
            if (invalidEntry) preserveUnreadable();
            return keys;
        } catch (IOException | RuntimeException invalid) {
            preserveUnreadable();
            return new JsonObject();
        }
    }

    private static boolean validKey(String key) {
        if (key.length() > 4096) return false;
        for (int index = 0; index < key.length(); index++) {
            char value = key.charAt(index);
            if (value <= 0x1f || value == 0x7f) return false;
        }
        return true;
    }

    public synchronized boolean save(JsonObject keys) {
        if (!loaded) load();
        if (savingBlocked) return false;
        JsonObject root = new JsonObject();
        root.add("keys", keys);
        try {
            JsonFileStore.write(file, root, true);
            return true;
        } catch (IOException | RuntimeException failure) {
            // Callers report a fixed message; exception text can contain credential data.
            return false;
        }
    }

    private void preserveUnreadable() {
        Path backup = file.resolveSibling(file.getFileName() + ".broken-" + System.currentTimeMillis());
        try {
            Files.copy(file, backup);
            restrictAccess(backup);
        } catch (IOException | RuntimeException cannotPreserve) {
            savingBlocked = true;
        }
    }

    static void restrictAccess(Path path) {
        try {
            if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
                Files.setPosixFilePermissions(path, Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
            } else {
                AclFileAttributeView acl = Files.getFileAttributeView(path, AclFileAttributeView.class);
                if (acl != null) acl.setAcl(List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW)
                        .setPrincipal(Files.getOwner(path)).setPermissions(EnumSet.allOf(AclEntryPermission.class)).build()));
            }
        } catch (IOException | RuntimeException unsupported) {
            // Best effort on filesystems without owner-only permissions.
        }
    }
}
