package mc.basalt.client.worlddownload;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.util.DirectoryLock;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionFile;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** A single writer owns the new world's lock and all region handles. */
public final class DownloadStore {
    private static final long MAX_PENDING_BYTES = 64L * 1024 * 1024;
    private final Path root;
    private final DirectoryLock lock;
    private final ThreadPoolExecutor writer;
    private final Map<Path, RegionFile> regions = new LinkedHashMap<>(16, 0.75f, true);
    private final Map<UUID, EntityLocation> entityLocations = new LinkedHashMap<>(256, 0.75f, true);
    private final Map<String, String> packContents = new LinkedHashMap<>();
    private final AtomicLong written = new AtomicLong();
    private final CompletableFuture<Void> completion = new CompletableFuture<>();
    private volatile Throwable failure;
    private long pendingBytes;

    public DownloadStore(Path saves, String name) throws IOException {
        Files.createDirectories(saves);
        root = Files.createTempDirectory(saves, "Basalt-" + DownloadPaths.safeName(name) + "-");
        lock = DirectoryLock.create(root);
        writer = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(128), task -> {
            Thread thread = new Thread(task, "Basalt world download");
            thread.setDaemon(false);
            return thread;
        }) {
            @Override protected void terminated() { finish(); }
        };
        writer.prestartCoreThread();
    }

    public Path root() { return root; }
    public long written() { return written.get(); }
    public Throwable failure() { return failure; }
    public CompletableFuture<Void> completion() { return completion; }

    public synchronized boolean hasCapacity() {
        return failure == null && !writer.isShutdown() && pendingBytes < MAX_PENDING_BYTES / 2 && writer.getQueue().remainingCapacity() > 4;
    }

    public boolean chunk(DownloadSnapshot.Chunk snapshot, boolean finalSnapshot) {
        long bytes = (long) snapshot.terrain().sizeInBytes() + snapshot.entities().sizeInBytes();
        return enqueue(() -> writeChunk(snapshot), bytes, finalSnapshot);
    }

    public boolean checkpoint(CompoundTag level, Map<UUID, CompoundTag> players, UUID local, Map<String, JsonElement> pack, boolean force) {
        long bytes = level.sizeInBytes() + players.values().stream().mapToLong(CompoundTag::sizeInBytes).sum()
                + pack.values().stream().mapToLong(json -> json.toString().length() * 2L).sum();
        return enqueue(() -> {
            for (var entry : pack.entrySet()) {
                String contents = new GsonBuilder().setPrettyPrinting().create().toJson(entry.getValue());
                if (contents.equals(packContents.get(entry.getKey()))) continue;
                Path path = root.resolve("datapacks/basalt_download").resolve(entry.getKey());
                atomicText(path, contents);
                packContents.put(entry.getKey(), contents);
            }
            for (var entry : players.entrySet()) {
                String directory = entry.getKey().equals(local) ? "playerdata" : "basalt/observed_players";
                atomicNbt(root.resolve(directory).resolve(entry.getKey() + ".dat"), entry.getValue());
            }
            atomicNbt(root.resolve("level.dat"), level);
        }, bytes, force);
    }

    public void close() { writer.shutdown(); }

    public boolean map(int id, CompoundTag data, boolean force) {
        CompoundTag rootTag = net.minecraft.nbt.NbtUtils.addCurrentDataVersion(new CompoundTag());
        rootTag.put("data", data);
        return enqueue(() -> atomicNbt(root.resolve("data/map_" + id + ".dat"), rootTag), rootTag.sizeInBytes(), force);
    }

    private boolean enqueue(IoTask task, long bytes, boolean force) {
        if (bytes > MAX_PENDING_BYTES) {
            failure = new IOException("A downloaded snapshot exceeds the 64 MiB writer limit");
            return false;
        }
        synchronized (this) {
            while (force && failure == null && pendingBytes + bytes > MAX_PENDING_BYTES && !writer.isShutdown()) {
                try { wait(100); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return false; }
            }
            if (failure != null || writer.isShutdown() || pendingBytes + bytes > MAX_PENDING_BYTES) return false;
            pendingBytes += bytes;
        }
        Runnable write = () -> {
            try { if (failure == null) task.run(); }
            catch (Throwable error) { failure = error; }
            finally { release(bytes); }
        };
        try { writer.execute(write); return true; }
        catch (RejectedExecutionException rejected) {
            if (force && !writer.isShutdown()) {
                try { writer.getQueue().put(write); return true; }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            }
            release(bytes);
            return false;
        }
    }

    private synchronized void release(long bytes) {
        pendingBytes -= bytes;
        notifyAll();
    }

    private void writeChunk(DownloadSnapshot.Chunk snapshot) throws IOException {
        Path dimension = DownloadPaths.dimension(root, snapshot.dimension());
        ChunkPos pos = new ChunkPos(snapshot.x(), snapshot.z());
        RegionFile terrainRegion = region(dimension.resolve("region"), pos);
        CompoundTag previous = terrainRegion.hasChunk(pos) ? read(terrainRegion, pos) : null;
        preserveInventories(previous, snapshot.terrain());
        write(terrainRegion, pos, snapshot.terrain());
        relocateEntities(snapshot, dimension, pos);
        write(region(dimension.resolve("entities"), pos), pos, snapshot.entities());
        written.incrementAndGet();
    }

    /** Unopened client containers must not erase contents observed during an earlier visit. */
    static void preserveInventories(CompoundTag previous, CompoundTag current) {
        if (previous == null) return;
        Map<BlockPosKey, CompoundTag> known = new LinkedHashMap<>();
        for (var tag : previous.getList("block_entities", 10)) {
            CompoundTag block = (CompoundTag) tag;
            if (block.getBoolean("basalt:observed_inventory")) known.put(BlockPosKey.of(block), block);
        }
        for (var tag : current.getList("block_entities", 10)) {
            CompoundTag block = (CompoundTag) tag;
            CompoundTag old = known.get(BlockPosKey.of(block));
            if (old != null && !block.getBoolean("basalt:inventory_invalidated") && !block.getBoolean("basalt:observed_inventory") && old.getString("id").equals(block.getString("id"))) {
                block.put("Items", old.getList("Items", 10).copy());
                block.putBoolean("basalt:observed_inventory", true);
            }
        }
    }

    private void relocateEntities(DownloadSnapshot.Chunk snapshot, Path dimension, ChunkPos pos) throws IOException {
        trackEntities(snapshot.entities().getList("Entities", 10), new EntityLocation(dimension, pos));
    }

    private void trackEntities(ListTag entities, EntityLocation location) throws IOException {
        for (var value : entities) {
            CompoundTag tag = (CompoundTag) value;
            if (!tag.hasUUID("UUID")) continue;
            UUID id = tag.getUUID("UUID");
            EntityLocation old = entityLocations.put(id, location);
            if (entityLocations.size() > 131072) {
                Iterator<UUID> oldest = entityLocations.keySet().iterator();
                oldest.next();
                oldest.remove();
            }
            if (old != null && !old.equals(location)) {
                RegionFile file = region(old.dimension().resolve("entities"), old.pos());
                CompoundTag data = read(file, old.pos());
                if (data != null) {
                    removeEntity(data.getList("Entities", 10), id);
                    write(file, old.pos(), data);
                }
            }
            trackEntities(tag.getList("Passengers", 10), location);
        }
    }

    private static void removeEntity(ListTag entities, UUID id) {
        entities.removeIf(entity -> entity instanceof CompoundTag tag && tag.hasUUID("UUID") && id.equals(tag.getUUID("UUID")));
        for (var entity : entities) removeEntity(((CompoundTag) entity).getList("Passengers", 10), id);
    }

    private RegionFile region(Path directory, ChunkPos pos) throws IOException {
        Path path = directory.resolve("r." + (pos.x >> 5) + "." + (pos.z >> 5) + ".mca");
        RegionFile file = regions.get(path);
        if (file != null) return file;
        Files.createDirectories(directory);
        file = DownloadPlatform.region(path, directory);
        regions.put(path, file);
        if (regions.size() > 8) {
            Iterator<RegionFile> oldest = regions.values().iterator();
            RegionFile evicted = oldest.next();
            oldest.remove();
            evicted.close();
        }
        return file;
    }

    private static CompoundTag read(RegionFile file, ChunkPos pos) throws IOException {
        try (var input = file.getChunkDataInputStream(pos)) { return input == null ? null : NbtIo.read(input); }
    }

    private static void write(RegionFile file, ChunkPos pos, CompoundTag tag) throws IOException {
        try (var output = file.getChunkDataOutputStream(pos)) { NbtIo.write(tag, output); }
    }

    private static void atomicNbt(Path destination, CompoundTag tag) throws IOException {
        Files.createDirectories(destination.getParent());
        Path temporary = destination.resolveSibling(destination.getFileName() + ".tmp");
        try (OutputStream output = Files.newOutputStream(temporary)) { NbtIo.writeCompressed(tag, output); }
        replace(temporary, destination);
    }

    private static void atomicText(Path destination, String text) throws IOException {
        Files.createDirectories(destination.getParent());
        Path temporary = destination.resolveSibling(destination.getFileName() + ".tmp");
        Files.writeString(temporary, text);
        replace(temporary, destination);
    }

    private static void replace(Path temporary, Path destination) throws IOException {
        try { Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException ignored) { Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING); }
    }

    private void finish() {
        for (RegionFile file : regions.values()) {
            try { file.close(); }
            catch (Exception error) { failure = error; }
        }
        try { lock.close(); }
        catch (IOException error) { failure = error; }
        if (failure == null) completion.complete(null);
        else completion.completeExceptionally(failure);
    }

    @FunctionalInterface private interface IoTask { void run() throws IOException; }
    private record EntityLocation(Path dimension, ChunkPos pos) { }
    private record BlockPosKey(int x, int y, int z) {
        static BlockPosKey of(CompoundTag tag) { return new BlockPosKey(tag.getInt("x"), tag.getInt("y"), tag.getInt("z")); }
    }
}
