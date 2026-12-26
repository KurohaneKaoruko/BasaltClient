package mc.basalt.client.worlddownload;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.session.SessionIsolation;
import mc.basalt.client.system.commands.CommandManager;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.misc.WorldDownload;
import mc.basalt.client.ui.notifications.NotificationManager;
import mc.basalt.client.ui.theme.Lang;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Foreground-only capture. The store never reads live game objects. */
public final class WorldDownloadService {
    private static Session active;
    private static DownloadStore closing;
    private static Path lastPath;

    private WorldDownloadService() { }

    private static WorldDownload module() {
        if (!Modules.initialized()) return null;
        var module = Modules.get().getByName("WorldDownload");
        return module instanceof WorldDownload download ? download : null;
    }

    public static void tick() {
        if (SessionIsolation.isBackgroundContext()) return;
        Minecraft client = Minecraft.getInstance();
        if (closing != null && closing.completion().isDone()) closing = null;
        WorldDownload module = module();
        if (module == null || !module.isEnabled()) return;
        if (client.level == null || client.player == null || client.getConnection() == null || client.hasSingleplayerServer()) {
            stop();
            return;
        }
        try {
            if (active == null && closing == null) {
                active = new Session(client, module);
                lastPath = active.store.root();
                CommandManager.addChatMessage(Lang.get("开始下载世界：", "Downloading world: ") + lastPath.getFileName()
                        + Lang.get("。关闭功能后可从单人游戏打开。", ". Disable WorldDownload before opening it in singleplayer."));
            }
            if (active == null) return;
            if (active.connection != client.getConnection()) { stop(); return; }
            if (active.store.failure() != null) throw new IllegalStateException("World download write failed", active.store.failure());
            if (active.level != client.level) active.attach(client.level);
            if (active.menu != null && active.menu != client.player.containerMenu) active.menu = null;
            long now = now();
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(4);
            for (int i = 0; i < module.chunksPerTick.get().intValue() && active.store.hasCapacity(); i++) {
                Long key = active.schedule.next(now, (long) (module.updateInterval.get() * 1000));
                if (key == null || !active.capture(active.chunks.get(key), false)) break;
                if (System.nanoTime() >= deadline) break;
            }
            if (now - active.lastCheckpoint >= module.playerInterval.get() * 1000 && active.store.hasCapacity()) {
                active.checkpoint(false);
            }
        } catch (Exception error) { fail(error); }
    }

    public static void chunkPacket(ClientboundLevelChunkWithLightPacket packet) {
        Session session = foreground();
        if (session == null) return;
        LevelChunk chunk = session.level.getChunkSource().getChunk(packet.getX(), packet.getZ(), false);
        if (chunk == null) return;
        packet.getChunkData().getBlockEntitiesTagsConsumer(packet.getX(), packet.getZ()).accept((pos, type, tag) -> {
            if (tag != null) {
                CompoundTag copy = tag.copy();
                copy.putString("id", net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type).toString());
                session.received.put(pos.immutable(), copy);
                if (copy.contains("Items", 9)) session.inventories.remove(pos);
            }
        });
        session.add(chunk);
    }

    public static void blockEntityPacket(ClientboundBlockEntityDataPacket packet) {
        Session session = foreground();
        if (session != null && packet.getTag() != null) {
            CompoundTag copy = packet.getTag().copy();
            copy.putString("id", net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(packet.getType()).toString());
            session.received.put(packet.getPos().immutable(), copy);
            if (copy.contains("Items", 9)) session.inventories.remove(packet.getPos());
        }
    }

    public static void mapPacket(net.minecraft.network.protocol.game.ClientboundMapItemDataPacket packet) {
        Session session = foreground();
        if (session != null) session.maps.add(DownloadPlatform.mapId(packet));
    }

    public static void unload(ClientLevel level, LevelChunk chunk) {
        Session session = foreground();
        if (session == null || session.level != level) return;
        try {
            session.capture(chunk, true);
            long key = chunk.getPos().toLong();
            session.chunks.remove(key);
            session.schedule.unload(key);
            session.received.keySet().removeIf(pos -> (pos.getX() >> 4) == chunk.getPos().x && (pos.getZ() >> 4) == chunk.getPos().z);
            session.inventories.keySet().removeIf(pos -> (pos.getX() >> 4) == chunk.getPos().x && (pos.getZ() >> 4) == chunk.getPos().z);
        } catch (Exception error) { fail(error); }
    }

    /** Called before Minecraft drops or replaces its current level and player. */
    public static void beforeLevelChange() {
        Session session = foreground();
        if (session == null) return;
        try { session.flush(); session.level = null; }
        catch (Exception error) { fail(error); }
    }

    public static void interacted(BlockPos pos) {
        Session session = foreground();
        if (session == null) return;
        session.interaction = pos.immutable();
        session.interactionTime = now();
    }

    public static void openedContainer() {
        Session session = foreground();
        if (session == null) return;
        session.menu = null;
        session.menuSynchronized = false;
        if (session.interaction != null && now() - session.interactionTime < 2000) {
            session.menu = Minecraft.getInstance().player.containerMenu;
            session.containerPos = session.interaction;
        }
        session.interaction = null;
    }

    public static void containerChanged(int containerId, boolean complete) {
        Session session = foreground();
        if (session != null && session.menu != null && session.menu.containerId == containerId) {
            if (complete) session.menuSynchronized = true;
            try { session.captureContainer(); }
            catch (Exception error) { fail(error); }
        }
    }

    public static void blockChanging(BlockPos pos, net.minecraft.world.level.block.state.BlockState next) {
        Session session = foreground();
        if (session == null) return;
        var previous = session.level.getBlockState(pos);
        if (previous.getBlock() == next.getBlock()) return;
        // A replacement block must not inherit an earlier container's observed contents.
        session.received.remove(pos);
        CompoundTag invalidated = new CompoundTag();
        if (previous.hasBlockEntity() || next.hasBlockEntity()) {
            invalidated.putBoolean("basalt:inventory_invalidated", true);
            session.inventories.put(pos.immutable(), invalidated);
        }
    }

    public static Path path() { return active == null ? lastPath : active.store.root(); }
    public static String status() {
        if (active != null) return Lang.get("下载中，已写入区块快照：", "Downloading; chunk snapshots written: ") + active.store.written();
        return closing == null ? Lang.get("未在下载", "Not downloading") : Lang.get("正在完成存档写入", "Finishing world writes");
    }

    public static void stop() {
        if (SessionIsolation.isBackgroundContext()) return;
        Session session = active;
        if (session == null) return;
        active = null;
        boolean flushed = true;
        try { session.flush(); }
        catch (Exception error) { flushed = false; report(error); }
        boolean captured = flushed;
        closing = session.store;
        session.store.close();
        session.store.completion().whenComplete((ignored, error) -> Minecraft.getInstance().execute(() -> {
            if (error != null) report(error);
            else if (captured) NotificationManager.success(Lang.get("世界下载完成", "World download complete"), session.store.root().getFileName().toString());
        }));
    }

    public static void shutdown() {
        stop();
        if (closing != null) {
            try { closing.completion().get(30, TimeUnit.SECONDS); }
            catch (Exception error) { BasaltClient.LOG.error("Could not finish the downloaded world before shutdown", error); }
        }
    }

    private static void fail(Exception error) {
        report(error);
        Session failed = active;
        active = null;
        if (failed != null) { closing = failed.store; failed.store.close(); }
        WorldDownload module = module();
        if (module != null && module.isEnabled()) module.disable();
    }

    private static void report(Throwable error) {
        BasaltClient.LOG.error("World download failed", error);
        NotificationManager.error(Lang.get("世界下载失败", "World download failed"), Lang.get("已保留成功写入的数据，请检查日志。", "Written data was retained. Check the log."));
    }

    private static Session foreground() {
        Minecraft client = Minecraft.getInstance();
        return active != null && client.isSameThread() && !SessionIsolation.isBackgroundContext()
                && active.connection == client.getConnection()
                && active.level != null && active.level == client.level ? active : null;
    }

    private static long now() { return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()); }

    private static final class Session {
        final Minecraft client;
        final WorldDownload module;
        final DownloadRegistryData registry;
        final DownloadStore store;
        final net.minecraft.client.multiplayer.ClientPacketListener connection;
        final Map<Long, LevelChunk> chunks = new LinkedHashMap<>();
        final Map<BlockPos, CompoundTag> received = new HashMap<>();
        final Map<BlockPos, CompoundTag> inventories = new HashMap<>();
        final Map<String, DownloadSchedule> schedules = new HashMap<>();
        final java.util.Set<Integer> maps = new java.util.LinkedHashSet<>();
        DownloadSchedule schedule = new DownloadSchedule();
        ClientLevel level;
        long lastCheckpoint;
        int savedRegistryRevision = -1;
        BlockPos interaction;
        long interactionTime;
        BlockPos containerPos;
        AbstractContainerMenu menu;
        boolean menuSynchronized;
        ListTag enderItems;

        Session(Minecraft client, WorldDownload module) throws java.io.IOException {
            this.client = client;
            this.module = module;
            connection = client.getConnection();
            registry = new DownloadRegistryData(client.level);
            store = new DownloadStore(client.getLevelSource().getBaseDir(), module.worldName.get());
            try { attach(client.level); checkpoint(true); }
            catch (RuntimeException failure) { store.close(); throw failure; }
        }

        void attach(ClientLevel next) {
            if (level != null) flush();
            level = next;
            registry.visit(next);
            schedule = schedules.computeIfAbsent(next.dimension().location().toString(), ignored -> new DownloadSchedule());
            int radius = Math.max(2, Math.min(128, client.options.renderDistance().get())) + 3;
            int cx = client.player.blockPosition().getX() >> 4;
            int cz = client.player.blockPosition().getZ() >> 4;
            for (int x = cx - radius; x <= cx + radius; x++) {
                for (int z = cz - radius; z <= cz + radius; z++) {
                    LevelChunk chunk = next.getChunkSource().getChunk(x, z, false);
                    if (chunk != null) add(chunk);
                }
            }
        }

        void add(LevelChunk chunk) {
            chunks.put(chunk.getPos().toLong(), chunk);
            schedule.load(chunk.getPos().toLong());
        }

        boolean capture(LevelChunk chunk, boolean force) {
            if (chunk == null || level == null) return false;
            DownloadSnapshot.Chunk snapshot = DownloadSnapshot.chunk(level, chunk, module.entities.get(), received, inventories);
            boolean accepted = store.chunk(snapshot, force);
            if (accepted) schedule.saved(chunk.getPos().toLong(), now());
            return accepted;
        }

        void checkpoint(boolean force) {
            if (level == null || client.player == null || client.level != level) return;
            Map<UUID, CompoundTag> players = new LinkedHashMap<>();
            CompoundTag local = null;
            if (module.players.get()) {
                for (var player : level.players()) players.put(player.getUUID(), DownloadSnapshot.player(player));
                local = DownloadSnapshot.player(client.player);
                if (enderItems != null) local.put("EnderItems", enderItems.copy());
                players.put(client.player.getUUID(), local.copy());
            } else {
                // A minimal landing position still avoids spawning in an uncaptured dimension.
                local = new CompoundTag();
                CompoundTag position = DownloadSnapshot.player(client.player);
                for (String key : List.of("Pos", "Rotation", "Dimension")) local.put(key, position.get(key).copy());
            }
            saveMaps(force);
            Map<String, com.google.gson.JsonElement> pack = savedRegistryRevision == registry.revision() ? Map.of() : registry.files();
            if (store.checkpoint(DownloadSnapshot.level(client, module.worldName.get(), registry.dimensions(), local), players,
                    client.player.getUUID(), pack, force)) {
                savedRegistryRevision = registry.revision();
                lastCheckpoint = now();
            }
        }

        void flush() {
            if (level == null) return;
            for (LevelChunk chunk : new ArrayList<>(chunks.values())) capture(chunk, true);
            checkpoint(true);
            for (long key : chunks.keySet()) schedule.unload(key);
            chunks.clear();
            received.clear();
            inventories.clear();
            menu = null;
            interaction = null;
            menuSynchronized = false;
        }

        void captureContainer() {
            if (!module.containers.get() || !menuSynchronized || menu == null || client.player == null || client.player.containerMenu != menu || level == null) return;
            BlockEntity block = level.getBlockEntity(containerPos);
            List<Slot> slots = menu.slots.stream().filter(slot -> slot.container != client.player.getInventory())
                    .sorted(java.util.Comparator.comparingInt(Slot::getContainerSlot)).toList();
            if (block instanceof net.minecraft.world.level.block.entity.EnderChestBlockEntity && slots.size() == 27) {
                enderItems = items(slots);
                return;
            }
            if (!(block instanceof Container container)) return;
            int size = container.getContainerSize();
            var state = level.getBlockState(containerPos);
            if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE && slots.size() == size * 2) {
                BlockPos other = containerPos.relative(ChestBlock.getConnectedDirection(state));
                if (!(level.getBlockEntity(other) instanceof Container)) return;
                BlockPos first = state.getValue(ChestBlock.TYPE) == ChestType.RIGHT ? containerPos : other;
                BlockPos second = first.equals(containerPos) ? other : containerPos;
                inventory(first, slots.subList(0, size));
                inventory(second, slots.subList(size, size * 2));
            } else if (slots.size() == size && size <= 256) {
                inventory(containerPos, slots);
            }
        }

        void inventory(BlockPos pos, List<Slot> slots) {
            BlockEntity block = level.getBlockEntity(pos);
            if (block == null) return;
            CompoundTag known = DownloadPlatform.blockEntity(block, level);
            known.put("Items", items(slots));
            known.putBoolean("basalt:observed_inventory", true);
            inventories.put(pos.immutable(), known);
        }

        ListTag items(List<Slot> slots) {
            ListTag items = new ListTag();
            for (int i = 0; i < slots.size(); i++) {
                if (!slots.get(i).hasItem()) continue;
                CompoundTag item = DownloadPlatform.item(slots.get(i), level);
                item.putByte("Slot", (byte) i);
                items.add(item);
            }
            return items;
        }

        void saveMaps(boolean force) {
            var iterator = maps.iterator();
            while (iterator.hasNext()) {
                int id = iterator.next();
                CompoundTag data = DownloadPlatform.mapData(level, id);
                if (data != null && !store.map(id, data, force)) break;
                iterator.remove();
            }
        }
    }
}
