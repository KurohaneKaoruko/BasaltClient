package mc.basalt.client.system.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import mc.basalt.client.BasaltClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Local locations isolated by save directory or server address, then dimension. */
public final class WaypointManager {
    public record Waypoint(String name, String world, String dimension, int x, int y, int z) {
    }

    private record Key(String world, String dimension, String name) {
    }

    private static final WaypointManager INSTANCE = new WaypointManager();
    private final Map<Key, Waypoint> waypoints = new LinkedHashMap<>();
    private boolean savingBlocked;

    private WaypointManager() {
    }

    public static WaypointManager get() {
        return INSTANCE;
    }

    private static Path file() {
        return BasaltClient.PLATFORM.getGameDir().resolve("basalt/waypoints.json");
    }

    public synchronized void load() {
        if (BasaltClient.PLATFORM == null) return;
        load(file());
    }

    synchronized void load(Path path) {
        waypoints.clear();
        savingBlocked = false;
        if (Files.notExists(path)) return;
        try {
            JsonObject root = JsonFileStore.read(path);
            if (!root.has("waypoints") || !root.get("waypoints").isJsonArray()) {
                throw new IllegalArgumentException("Expected a waypoint array");
            }
            JsonArray entries = root.getAsJsonArray("waypoints");
            for (var element : entries) {
                if (!element.isJsonObject()) continue;
                JsonObject entry = element.getAsJsonObject();
                try {
                    Waypoint waypoint = new Waypoint(
                            ConfigValues.string(entry.get("name")).strip(),
                            ConfigValues.string(entry.get("world")).strip(),
                            ConfigValues.string(entry.get("dimension")).strip(),
                            ConfigValues.integer(entry.get("x")),
                            ConfigValues.integer(entry.get("y")),
                            ConfigValues.integer(entry.get("z")));
                    Key key = key(waypoint.name(), waypoint.world(), waypoint.dimension());
                    if (isValidName(waypoint.name()) && isValidWorld(waypoint.world())
                            && isValidDimension(waypoint.dimension())
                            && !waypoints.containsKey(key)) {
                        waypoints.put(key, waypoint);
                    }
                } catch (RuntimeException ignored) {
                    // Ignore malformed entries without discarding valid waypoints.
                }
            }
        } catch (IOException | RuntimeException e) {
            savingBlocked = true;
            BasaltClient.LOG.error("Failed to load waypoints from {}", path, e);
        }
    }

    public synchronized boolean add(String name, String world, String dimension, int x, int y, int z) {
        String cleanName = name == null ? "" : name.strip();
        String cleanWorld = world == null ? "" : world.strip();
        String cleanDimension = dimension == null ? "" : dimension.strip();
        if (savingBlocked || !isValidName(cleanName) || !isValidWorld(cleanWorld)
                || !isValidDimension(cleanDimension)) return false;
        Key key = key(cleanName, cleanWorld, cleanDimension);
        if (waypoints.containsKey(key)) return false;
        Waypoint waypoint = new Waypoint(cleanName, cleanWorld, cleanDimension, x, y, z);
        waypoints.put(key, waypoint);
        if (!save()) {
            waypoints.remove(key);
            return false;
        }
        return true;
    }

    public synchronized boolean remove(String name, String world, String dimension) {
        if (savingBlocked || name == null || world == null || dimension == null) return false;
        Key key = key(name.strip(), world.strip(), dimension.strip());
        Waypoint removed = waypoints.remove(key);
        if (removed == null) return false;
        if (!save()) {
            waypoints.put(key, removed);
            return false;
        }
        return true;
    }

    public synchronized List<Waypoint> list() {
        return sorted(waypoints.values());
    }

    public synchronized List<Waypoint> list(String world, String dimension) {
        if (world == null || dimension == null) return List.of();
        return sorted(waypoints.values().stream()
                .filter(waypoint -> waypoint.world().equals(world) && waypoint.dimension().equals(dimension))
                .toList());
    }

    public static String currentWorld() {
        return currentWorld(Minecraft.getInstance());
    }

    static String currentWorld(Minecraft client) {
        if (client == null || client.level == null) return null;
        IntegratedServer integrated = client.getSingleplayerServer();
        if (integrated != null) {
            return singleplayerWorld(integrated.getWorldPath(LevelResource.ROOT));
        }
        ServerData server = client.getCurrentServer();
        return serverWorld(server == null ? null : server.ip);
    }

    static String singleplayerWorld(Path directory) {
        return directory == null ? null : "singleplayer:" + directory.toAbsolutePath().normalize();
    }

    static String serverWorld(String address) {
        return address == null || address.isBlank() ? null : "server:" + address.strip().toLowerCase(Locale.ROOT);
    }

    public static boolean isValidName(String name) {
        return name != null && name.matches("[\\w-]{1,32}");
    }

    private static boolean isValidWorld(String world) {
        return world != null && !world.isBlank() && world.length() <= 4096;
    }

    private static boolean isValidDimension(String dimension) {
        return dimension != null && dimension.length() <= 128
                && dimension.matches("[a-z0-9_.-]+:[a-z0-9/._-]+");
    }

    private static Key key(String name, String world, String dimension) {
        return new Key(world, dimension, name.toLowerCase(Locale.ROOT));
    }

    private static List<Waypoint> sorted(Iterable<Waypoint> values) {
        List<Waypoint> result = new ArrayList<>();
        values.forEach(result::add);
        result.sort(Comparator.comparing(Waypoint::world).thenComparing(Waypoint::dimension)
                .thenComparing(Waypoint::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(result);
    }

    private boolean save() {
        return BasaltClient.PLATFORM == null || save(file());
    }

    synchronized boolean save(Path path) {
        if (savingBlocked) return false;
        JsonArray entries = new JsonArray();
        for (Waypoint waypoint : list()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("name", waypoint.name());
            entry.addProperty("world", waypoint.world());
            entry.addProperty("dimension", waypoint.dimension());
            entry.addProperty("x", waypoint.x());
            entry.addProperty("y", waypoint.y());
            entry.addProperty("z", waypoint.z());
            entries.add(entry);
        }
        JsonObject root = new JsonObject();
        root.add("waypoints", entries);
        try {
            JsonFileStore.write(path, root);
            return true;
        } catch (IOException | RuntimeException e) {
            BasaltClient.LOG.error("Failed to save waypoints to {}", path, e);
            return false;
        }
    }
}
