package mc.basalt.client.worlddownload;

import com.google.gson.JsonObject;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.util.DirectoryLock;
import net.minecraft.world.level.ChunkPos;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/** Real Anvil files and world locks in disposable directories, never existing worlds. */
public final class WorldDownloadTests {
    private static int checks;
    private static final java.util.List<DownloadStore> stores = new java.util.ArrayList<>();

    public static void main(String[] args) throws Exception {
        scheduling();
        paths();
        inventories();
        Path directory = Files.createTempDirectory("basalt-world-download-test-");
        try { storage(directory); failure(directory); passengers(directory); }
        finally {
            for (DownloadStore store : stores) {
                store.close();
                try { store.completion().get(10, TimeUnit.SECONDS); }
                catch (ExecutionException expectedFailure) { }
            }
            stores.clear();
            try (var paths = Files.walk(directory)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        System.out.println("World download checks passed: " + checks);
    }

    private static void scheduling() {
        DownloadSchedule schedule = new DownloadSchedule();
        check(schedule.next(100, 1000) == null, "An empty cache has no downloads");
        schedule.load(1);
        check(schedule.next(100, 1000) == 1, "A new chunk downloads immediately");
        schedule.saved(1, 100);
        check(schedule.next(1099, 1000) == null, "A saved chunk waits for its full update interval");
        check(schedule.next(1100, 1000) == 1, "A saved chunk becomes eligible at the configured boundary");
        schedule.load(2);
        check(schedule.next(1100, 1000) == 2, "New chunks take priority over refreshes");
        schedule.saved(2, 1100);
        schedule.load(3);
        schedule.saved(3, 1100);
        schedule.saved(1, 1100);
        check(schedule.next(2100, 1000) == 2, "Saved chunks rotate fairly");
        schedule.unload(2);
        check(schedule.next(2100, 1000) == 3, "Unloaded chunks leave the refresh queue");
        schedule.load(2);
        check(schedule.next(1500, 1000) == null, "Reloading does not bypass the previous update interval");
        check(schedule.next(2100, 5000) == null, "Increasing the interval applies to already saved chunks");
        check(schedule.next(1200, 100) != null, "Reducing the interval applies immediately");
    }

    private static void paths() {
        Path root = Path.of("download-test-root");
        check(DownloadPaths.dimension(root, "minecraft:overworld").equals(root), "Overworld uses the world root");
        check(DownloadPaths.dimension(root, "minecraft:the_nether").equals(root.resolve("DIM-1")), "Nether uses the standard directory");
        check(DownloadPaths.dimension(root, "minecraft:the_end").equals(root.resolve("DIM1")), "End uses the standard directory");
        check(DownloadPaths.dimension(root, "modid:outer/moon").equals(root.resolve("dimensions/modid/outer/moon")), "Modded dimension namespaces retain their paths");
        for (String id : new String[] {"mod:../escape", "mod:a/../escape", "../mod:path", "mod:/absolute", "mod:a//b", "mod:a\\b", "mod:a:b"}) {
            try { DownloadPaths.dimension(root, id); throw new AssertionError("Unsafe path accepted: " + id); }
            catch (IllegalArgumentException expected) { checks++; }
        }
        check(!DownloadPaths.safeName("../服务器:世界").contains("/"), "Server names cannot select another save directory");
        check(DownloadPaths.safeName("x".repeat(100)).length() == 48, "Save-name length is bounded");
    }

    private static void inventories() {
        CompoundTag previous = terrain(0, 0, "mod:machine");
        CompoundTag old = block(previous);
        old.putBoolean("basalt:observed_inventory", true);
        ListTag items = new ListTag();
        CompoundTag item = new CompoundTag();
        item.putString("id", "mod:stored_item");
        items.add(item);
        old.put("Items", items);
        CompoundTag current = terrain(0, 0, "mod:machine");
        DownloadStore.preserveInventories(previous, current);
        check(block(current).getList("Items", 10).equals(items), "Reloading an unopened modded container retains observed contents");
        check(block(current).getBoolean("basalt:observed_inventory"), "Preserved contents remain marked as observed");
        current = terrain(0, 0, "mod:different_machine");
        DownloadStore.preserveInventories(previous, current);
        check(!block(current).contains("Items"), "A different block entity never inherits old contents");
        current = terrain(0, 0, "mod:machine");
        block(current).putBoolean("basalt:inventory_invalidated", true);
        DownloadStore.preserveInventories(previous, current);
        check(!block(current).contains("Items"), "Destroying and replacing a container clears observed inventory");
        current = terrain(0, 0, "mod:machine");
        block(current).putBoolean("basalt:observed_inventory", true);
        block(current).put("Items", new ListTag());
        DownloadStore.preserveInventories(previous, current);
        check(block(current).getList("Items", 10).isEmpty(), "An explicitly observed empty container stays empty");
    }

    private static void storage(Path directory) throws Exception {
        DownloadStore store = createStore(directory, "isolated");
        DownloadStore second = createStore(directory, "isolated");
        check(!store.root().equals(second.root()), "Separate downloads never overwrite one another");
        second.close();
        second.completion().get(10, TimeUnit.SECONDS);
        check(isLocked(store.root()), "The active download locks its world against singleplayer writes");
        UUID entity = UUID.randomUUID();
        store.chunk(snapshot("minecraft:overworld", -33, -1, entity, "mod:original"), true);
        store.chunk(snapshot("mod:moon", 5, 7, entity, "mod:replacement"), true);
        for (int i = 0; i < 12; i++) store.chunk(snapshot("minecraft:the_nether", i * 32, -64, null, "mod:terrain"), true);
        UUID local = UUID.randomUUID(), remote = UUID.randomUUID();
        CompoundTag player = new CompoundTag();
        player.putString("Dimension", "mod:moon");
        CompoundTag level = new CompoundTag();
        level.put("Data", player.copy());
        JsonObject pack = new JsonObject();
        pack.addProperty("fixture", true);
        check(store.checkpoint(level, Map.of(local, player, remote, player.copy()), local, Map.of("pack.mcmeta", pack), true), "Final metadata is queued behind chunks");
        CompoundTag map = new CompoundTag();
        map.putByteArray("colors", new byte[] {1, 2, 3});
        store.map(42, map, true);
        store.close();
        store.completion().get(20, TimeUnit.SECONDS);
        check(store.written() == 14, "Closing drains the full chunk queue");
        check(!DirectoryLock.isLocked(store.root()), "Finishing unlocks the world for singleplayer");
        check(!store.hasCapacity(), "A closed writer rejects new snapshots");
        check(Files.exists(store.root().resolve("level.dat")), "A standard level.dat is written");
        check(Files.exists(store.root().resolve("playerdata/" + local + ".dat")), "Local player uses the standard playerdata directory");
        check(!Files.exists(store.root().resolve("playerdata/" + remote + ".dat")), "Observed remote players do not become fabricated player saves");
        check(Files.exists(store.root().resolve("basalt/observed_players/" + remote + ".dat")), "Remote observations are preserved separately");
        check(Files.exists(store.root().resolve("datapacks/basalt_download/pack.mcmeta")), "Dimension restoration datapack is written");
        check(readCompressed(store.root().resolve("data/map_42.dat")).getCompound("data").getByteArray("colors")[2] == 3, "Map pixels survive compressed saved-data storage");
        Path modded = store.root().resolve("dimensions/mod/moon");
        try (var region = DownloadPlatform.region(modded.resolve("region/r.0.0.mca"), modded.resolve("region"))) {
            try (var input = region.getChunkDataInputStream(new ChunkPos(5, 7))) {
                check(block(NbtIo.read(input)).getString("id").equals("mod:replacement"), "Namespaced modded block data survives Anvil roundtrip");
            }
        }
        Path oldEntities = store.root().resolve("entities");
        try (var region = DownloadPlatform.region(oldEntities.resolve("r.-2.-1.mca"), oldEntities)) {
            try (var input = region.getChunkDataInputStream(new ChunkPos(-33, -1))) {
                check(NbtIo.read(input).getList("Entities", 10).isEmpty(), "Moving entities are removed from their previous saved chunk and dimension");
            }
        }
        try (var region = DownloadPlatform.region(modded.resolve("entities/r.0.0.mca"), modded.resolve("entities"))) {
            try (var input = region.getChunkDataInputStream(new ChunkPos(5, 7))) {
                check(NbtIo.read(input).getList("Entities", 10).getCompound(0).getUUID("UUID").equals(entity), "An entity retains its UUID in the new dimension");
            }
        }
    }

    private static void failure(Path directory) throws Exception {
        DownloadStore store = createStore(directory, "failure");
        Files.writeString(store.root().resolve("region"), "injected disk path conflict");
        store.chunk(snapshot("minecraft:overworld", 0, 0, null, "mod:block"), true);
        store.close();
        try { store.completion().get(10, TimeUnit.SECONDS); throw new AssertionError("A failed write was reported as successful"); }
        catch (ExecutionException expected) { checks++; }
        check(store.failure() != null, "Disk failures are retained for the user notification");
        check(!DirectoryLock.isLocked(store.root()), "Disk failure still releases the world lock");
    }

    private static void passengers(Path directory) throws Exception {
        DownloadStore store = createStore(directory, "passengers");
        UUID rider = UUID.randomUUID(), vehicle = UUID.randomUUID();
        var first = snapshot("minecraft:overworld", 0, 0, vehicle, "mod:block");
        CompoundTag nested = new CompoundTag();
        nested.putUUID("UUID", rider);
        nested.putString("id", "mod:rider");
        ListTag passengers = new ListTag();
        passengers.add(nested);
        first.entities().getList("Entities", 10).getCompound(0).put("Passengers", passengers);
        store.chunk(first, true);
        store.chunk(snapshot("minecraft:overworld", 1, 0, rider, "mod:block"), true);
        // Force more snapshots than the queue can hold, exercising final-save backpressure.
        for (int i = 0; i < 140; i++) store.chunk(snapshot("minecraft:overworld", 2, 0, null, "mod:revision_" + i), true);
        store.close();
        store.completion().get(30, TimeUnit.SECONDS);
        check(store.written() == 142, "Final saves drain correctly under queue backpressure");
        Path regions = store.root().resolve("entities");
        try (var region = DownloadPlatform.region(regions.resolve("r.0.0.mca"), regions)) {
            try (var input = region.getChunkDataInputStream(new ChunkPos(0, 0))) {
                CompoundTag tag = NbtIo.read(input);
                check(tag.getList("Entities", 10).getCompound(0).getList("Passengers", 10).isEmpty(),
                        "A dismounted passenger is removed from the previous saved vehicle");
            }
        }
        Path terrain = store.root().resolve("region");
        try (var region = DownloadPlatform.region(terrain.resolve("r.0.0.mca"), terrain)) {
            try (var input = region.getChunkDataInputStream(new ChunkPos(2, 0))) {
                check(block(NbtIo.read(input)).getString("id").equals("mod:revision_139"),
                        "The most recent revision wins when updates outnumber the queue");
            }
        }
    }

    private static DownloadSnapshot.Chunk snapshot(String dimension, int x, int z, UUID entity, String block) {
        CompoundTag entities = new CompoundTag();
        entities.putIntArray("Position", new int[] {x, z});
        ListTag list = new ListTag();
        if (entity != null) {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("UUID", entity);
            tag.putString("id", "mod:entity");
            list.add(tag);
        }
        entities.put("Entities", list);
        return new DownloadSnapshot.Chunk(dimension, x, z, terrain(x, z, block), entities);
    }

    private static CompoundTag terrain(int x, int z, String id) {
        CompoundTag terrain = new CompoundTag();
        terrain.putInt("xPos", x);
        terrain.putInt("zPos", z);
        ListTag blocks = new ListTag();
        CompoundTag block = new CompoundTag();
        block.putString("id", id);
        block.putInt("x", x * 16);
        block.putInt("y", 64);
        block.putInt("z", z * 16);
        block.putString("mod:payload", "observed-data");
        blocks.add(block);
        terrain.put("block_entities", blocks);
        return terrain;
    }

    private static CompoundTag block(CompoundTag terrain) { return terrain.getList("block_entities", 10).getCompound(0); }
    private static DownloadStore createStore(Path directory, String name) throws Exception {
        DownloadStore store = new DownloadStore(directory, name);
        stores.add(store);
        return store;
    }
    private static boolean isLocked(Path path) throws Exception {
        try { return DirectoryLock.isLocked(path); }
        catch (java.nio.channels.OverlappingFileLockException sameProcess) { return true; }
    }
    private static CompoundTag readCompressed(Path file) throws Exception {
        try (var input = Files.newInputStream(file)) { return NbtIo.readCompressed(input, NbtAccounter.unlimitedHeap()); }
    }
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
}
