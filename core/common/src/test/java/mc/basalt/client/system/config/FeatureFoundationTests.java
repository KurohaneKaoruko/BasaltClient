package mc.basalt.client.system.config;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.platform.Platform;
import mc.basalt.client.system.commands.CommandManager;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.settings.KeybindSetting;
import net.minecraft.client.KeyMapping;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.stream.IntStream;

/** Persistence and policy checks for client identity, shortcuts and waypoints. */
public final class FeatureFoundationTests {
    private static int checks;

    private FeatureFoundationTests() {
    }

    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("basalt-foundation-");
        var previousPlatform = BasaltClient.PLATFORM;
        BasaltClient.PLATFORM = null;
        try {
            friends(directory.resolve("friends.json"));
            macros(directory.resolve("macros.json"));
            waypoints(directory.resolve("waypoints.json"));
            waypointWriteFailure(directory.resolve("write-failure"));
            check(CommandManager.get().getCommands().stream().anyMatch(command -> command.getName().equals("waypoint")),
                    "Waypoint management is registered with the chat command system");
        } finally {
            BasaltClient.PLATFORM = previousPlatform;
            try (var files = Files.walk(directory)) {
                for (Path path : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        System.out.println("Feature foundation checks passed: " + checks);
        UtilityInteractionTests.main(args);
        ElytraFlightTests.main(args);
    }

    private static void friends(Path file) throws Exception {
        FriendManager manager = FriendManager.get();
        manager.load(file);
        check(manager.list().isEmpty(), "A missing friend file starts with an empty list");
        UUID alice = UUID.fromString("6c4e01a3-a3d1-4fe7-aee4-ff0100000001");
        UUID bob = UUID.fromString("6c4e01a3-a3d1-4fe7-aee4-ff0100000002");
        check(manager.add(alice, "Alice"), "A valid UUID and player name are added");
        check(!manager.add(alice, "Alice2"), "Duplicate UUIDs are rejected");
        check(!manager.add(bob, "  "), "Blank names are rejected");
        check(manager.save(file), "Friend list saves to a supplied path");
        manager.load(file);
        check(manager.list().size() == 1 && manager.list().getFirst().id().equals(alice),
                "Friend identities survive a save/load round trip");
        check(manager.isFriend(alice) && !manager.isFriend(bob), "Friend lookup is based on the stored UUID");
        check(manager.removeByName("aLiCe") && manager.list().isEmpty(), "Friend removal ignores name case");
        check(!manager.remove(bob), "Removing a missing UUID reports no change");

        Files.writeString(file, "{\"friends\":[{\"id\":\"bad\",\"name\":\"broken\"},"
                + "{\"id\":\"6c4e01a3-a3d1-4fe7-aee4-ff0100000002\",\"name\":\"Bob\"}]}");
        manager.load(file);
        check(manager.list().size() == 1 && manager.list().getFirst().name().equals("Bob"),
                "Malformed friend records do not discard valid records");
        check(manager.remove(bob), "Friend test data is removed after malformed-record checks");
    }

    private static void macros(Path file) throws Exception {
        MacroManager manager = MacroManager.get();
        manager.load(file);
        int key = IntStream.rangeClosed(GLFW.GLFW_KEY_SPACE, GLFW.GLFW_KEY_LAST)
                .filter(KeybindSetting::isValidKey)
                .filter(candidate -> Modules.get().getAll().stream().noneMatch(module -> module.getKey() == candidate))
                .filter(candidate -> !mc.basalt.client.system.modules.ai.AIControl.hasShortcutBinding(candidate))
                .findFirst().orElseThrow();

        String template = "Hello %player% at %x%,%y%,%z% in %dimension%";
        check(manager.add("greeting", key, template), "Valid named chat macro is accepted");
        check(!manager.add("GREETING", key + 1, "duplicate name"), "Macro names are case-insensitively unique");
        check(!manager.add("other", key, "duplicate key"), "Macro key bindings are unique");
        check(!manager.add("bad", -1, "invalid key"), "Unbound is not accepted as a macro key");
        check(!manager.add("bad name", key + 1, "invalid name"), "Macro names reject whitespace");
        check(!manager.add("empty", key + 1, "  "), "Empty macro messages are rejected");
        check(manager.isKeyBound(key), "Configured macro keys are discoverable for conflict checks");

        Module testModule = new Module("MacroConflict", "MacroConflict", "", Category.Misc) { };
        testModule.setKey(key);
        check(testModule.getKey() == -1, "Module bindings cannot take a key already assigned to a macro");

        check(manager.save(file), "Macros save to a supplied path");
        manager.load(file);
        check(manager.list().size() == 1 && manager.list().getFirst().key() == key
                        && manager.list().getFirst().message().equals(template),
                "Macro name, key and message survive a save/load round trip");
        check(MacroManager.expand(template, "Alex", -2, 64, 99, "minecraft:overworld")
                        .equals("Hello Alex at -2,64,99 in minecraft:overworld"),
                "Macro templates expand identity, block position and dimension placeholders");
        check(manager.remove("GREETING") && !manager.isKeyBound(key), "Macro removal ignores name case and releases its key");
    }

    private static void waypoints(Path file) throws Exception {
        WaypointManager manager = WaypointManager.get();
        Path saves = file.getParent().resolve("saves");
        String worldOne = WaypointManager.singleplayerWorld(saves.resolve("world-one"));
        String worldTwo = WaypointManager.singleplayerWorld(saves.resolve("world-two"));
        String overworld = "minecraft:overworld";
        String nether = "minecraft:the_nether";
        check(!worldOne.equals(worldTwo), "Different save directories stay isolated even when their display names match");
        check(worldOne.equals(WaypointManager.singleplayerWorld(saves.resolve("world-one/./"))),
                "A normalized save path identifies the same world");
        check("server:example.test:25570".equals(WaypointManager.serverWorld("  EXAMPLE.test:25570  ")),
                "Server address identity ignores casing and surrounding whitespace");
        check(!WaypointManager.serverWorld("example.test:25570").equals(WaypointManager.serverWorld("example.test:25571")),
                "Different server ports have separate waypoint identities");
        check(WaypointManager.currentWorld(null) == null && WaypointManager.serverWorld(" ") == null,
                "Unavailable world identities cannot share a fallback scope");
        manager.load(file);
        check(manager.list().isEmpty(), "A missing waypoint file starts empty");
        check(manager.add("base", worldOne, overworld, -120, 64, 305), "A valid waypoint is accepted");
        check(!manager.add("BASE", worldOne, overworld, 0, 70, 0), "Waypoint names are case-insensitively unique within a world and dimension");
        check(manager.add("base", worldOne, nether, 12, 50, -4), "The same waypoint name can be reused in another dimension");
        check(manager.add("base", worldTwo, overworld, 20, 70, 20), "The same waypoint name can be reused in another world");
        check(!manager.add("bad name", worldOne, overworld, 0, 0, 0), "Waypoint names reject whitespace");
        check(!manager.add("bad", worldOne, "invalid dimension", 0, 0, 0), "Dimension identifiers must be namespaced");
        check(!manager.add("bad", null, overworld, 0, 0, 0), "Waypoints cannot be created without a world identity");
        check(manager.list(worldOne, overworld).size() == 1 && manager.list(worldOne, nether).size() == 1
                        && manager.list(worldTwo, overworld).size() == 1,
                "World- and dimension-filtered lists do not mix locations");
        var savedWaypoints = manager.list();
        check(savedWaypoints.size() == 3 && manager.save(file), "All three waypoints save to a supplied path");

        manager.load(file);
        check(manager.list().equals(savedWaypoints), "All waypoint records survive a save/load round trip");
        check(manager.list(worldOne, overworld).getFirst().equals(new WaypointManager.Waypoint("base", worldOne, overworld, -120, 64, 305)),
                "Waypoint names, worlds, dimensions and coordinates survive persistence");
        check(manager.remove("BASE", worldOne, overworld) && manager.list(worldOne, overworld).isEmpty(),
                "Removing a waypoint ignores name case and is world and dimension scoped");
        check(manager.list(worldOne, nether).size() == 1 && manager.list(worldTwo, overworld).size() == 1,
                "Removing a waypoint leaves same-name entries in other scopes intact");
        check(!manager.remove("missing", worldOne, overworld), "Removing an unknown waypoint reports no change");

        malformedWaypoints(file);
    }

    private static void malformedWaypoints(Path file) throws Exception {
        WaypointManager manager = WaypointManager.get();
        Files.writeString(file, """
                {"waypoints":[
                  {"name":"bad name","world":"singleplayer:test","dimension":"minecraft:overworld","x":1,"y":2,"z":3},
                  {"name":"valid","world":"singleplayer:test","dimension":"minecraft:overworld","x":-8,"y":70,"z":91},
                  {"name":"fractional","world":"singleplayer:test","dimension":"minecraft:overworld","x":1.5,"y":2,"z":3},
                  {"name":123,"world":"singleplayer:test","dimension":"minecraft:overworld","x":1,"y":2,"z":3},
                  {"name":"missing_world","dimension":"minecraft:overworld","x":1,"y":2,"z":3},
                  {"name":"overflow","world":"singleplayer:test","dimension":"minecraft:overworld","x":2147483648,"y":2,"z":3},
                  {"name":"string_coordinate","world":"singleplayer:test","dimension":"minecraft:overworld","x":"4","y":2,"z":3}
                ]}
                """);
        manager.load(file);
        check(manager.list().size() == 1 && manager.list().getFirst().name().equals("valid"),
                "Malformed waypoint records do not discard valid records");

        String broken = "{\"waypoints\":";
        Files.writeString(file, broken);
        manager.load(file);
        check(!manager.add("new", "singleplayer:test", "minecraft:overworld", 0, 64, 0),
                "An unreadable waypoint file blocks mutations that would overwrite it");
        check(!manager.save(file) && Files.readString(file).equals(broken),
                "A failed waypoint load preserves the unreadable file exactly");
        Files.writeString(file, "{\"waypoints\":[]}");
        manager.load(file);
        check(manager.add("recovered", "singleplayer:test", "minecraft:overworld", 0, 64, 0),
                "Reloading a repaired waypoint file restores mutations");
    }

    private static void waypointWriteFailure(Path directory) throws Exception {
        Files.createDirectories(directory);
        Path file = directory.resolve("waypoints.json");
        WaypointManager manager = WaypointManager.get();
        manager.load(file);
        String world = "singleplayer:write-test";
        String dimension = "minecraft:overworld";
        check(manager.add("base", world, dimension, 12, 64, 8), "The persistence failure fixture has a valid waypoint");
        Path blockedDirectory = directory.resolve("blocked");
        Files.writeString(blockedDirectory, "keep this file");
        var previousPlatform = BasaltClient.PLATFORM;
        BasaltClient.PLATFORM = new TestPlatform(blockedDirectory);
        try {
            check(!manager.add("lost", world, dimension, 10, 64, 0) && manager.list().size() == 1,
                    "Failed waypoint saves roll back new entries");
            check(!manager.remove("base", world, dimension) && manager.list().size() == 1,
                    "Failed waypoint removals restore the original entry");
            check(Files.readString(blockedDirectory).equals("keep this file"), "Failed saves preserve the blocking file");
        } finally {
            BasaltClient.PLATFORM = previousPlatform;
        }
    }

    private record TestPlatform(Path directory) implements Platform {
        @Override public String getLoaderName() { return "test"; }
        @Override public String getModVersion() { return "test"; }
        @Override public Path getGameDir() { return directory; }
        @Override public void registerKeyMapping(KeyMapping mapping) { }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
