package mc.basalt.client.system.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import mc.basalt.client.BasaltClient;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Locally stored friend identities used by client-side target filters. */
public final class FriendManager {
    public record Friend(UUID id, String name) {
    }

    private static final FriendManager INSTANCE = new FriendManager();
    private final Map<UUID, Friend> friendsById = new LinkedHashMap<>();

    private FriendManager() {
    }

    public static FriendManager get() {
        return INSTANCE;
    }

    private static Path file() {
        return BasaltClient.PLATFORM.getGameDir().resolve("basalt/friends.json");
    }

    public synchronized void load() {
        if (BasaltClient.PLATFORM == null) return;
        load(file());
    }

    synchronized void load(Path path) {
        friendsById.clear();
        if (Files.notExists(path)) return;
        try {
            JsonObject root = JsonFileStore.read(path);
            if (!root.has("friends") || !root.get("friends").isJsonArray()) return;
            JsonArray entries = root.getAsJsonArray("friends");
            for (var element : entries) {
                if (!element.isJsonObject()) continue;
                JsonObject entry = element.getAsJsonObject();
                try {
                    UUID id = UUID.fromString(entry.get("id").getAsString());
                    String name = entry.get("name").getAsString().strip();
                    if (!name.isEmpty() && name.length() <= 64) friendsById.put(id, new Friend(id, name));
                } catch (RuntimeException ignored) {
                    // Ignore malformed entries without discarding valid friends.
                }
            }
        } catch (IOException | RuntimeException e) {
            BasaltClient.LOG.error("Failed to load friend list from {}", path, e);
        }
    }

    public synchronized boolean add(Player player) {
        if (player == null) return false;
        return add(player.getUUID(), player.getGameProfile().getName());
    }

    public synchronized boolean add(UUID id, String name) {
        String cleanName = name == null ? "" : name.strip();
        if (id == null || cleanName.isEmpty() || cleanName.length() > 64 || friendsById.containsKey(id)) return false;
        Friend added = new Friend(id, cleanName);
        friendsById.put(id, added);
        if (!save()) {
            friendsById.remove(id);
            return false;
        }
        return true;
    }

    public synchronized boolean remove(UUID id) {
        Friend removed = id == null ? null : friendsById.remove(id);
        if (removed == null) return false;
        if (!save()) {
            friendsById.put(id, removed);
            return false;
        }
        return true;
    }

    public synchronized boolean removeByName(String name) {
        if (name == null) return false;
        String normalized = name.strip().toLowerCase(Locale.ROOT);
        UUID id = friendsById.values().stream()
                .filter(friend -> friend.name().toLowerCase(Locale.ROOT).equals(normalized))
                .map(Friend::id)
                .findFirst().orElse(null);
        return remove(id);
    }

    public synchronized boolean isFriend(Player player) {
        return player != null && isFriend(player.getUUID());
    }

    public synchronized boolean isFriend(UUID id) {
        return id != null && friendsById.containsKey(id);
    }

    public synchronized List<Friend> list() {
        List<Friend> result = new ArrayList<>(friendsById.values());
        result.sort(Comparator.comparing(Friend::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(result);
    }

    private boolean save() {
        return BasaltClient.PLATFORM == null || save(file());
    }

    synchronized boolean save(Path path) {
        JsonArray entries = new JsonArray();
        for (Friend friend : list()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", friend.id().toString());
            entry.addProperty("name", friend.name());
            entries.add(entry);
        }
        JsonObject root = new JsonObject();
        root.add("friends", entries);
        try {
            JsonFileStore.write(path, root);
            return true;
        } catch (IOException | RuntimeException e) {
            BasaltClient.LOG.error("Failed to save friend list to {}", path, e);
            return false;
        }
    }

    public static Player findOnlinePlayer(String name) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || name == null) return null;
        return client.level.players().stream()
                .filter(player -> player != client.player)
                .filter(player -> player.getGameProfile().getName().equalsIgnoreCase(name))
                .findFirst().orElse(null);
    }
}
