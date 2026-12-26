package mc.basalt.client.worlddownload;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;

import java.io.IOException;
import java.nio.file.Path;

/** The only storage API differences between 1.21.1 and Forge 1.20.1. */
public final class DownloadPlatform {
    private DownloadPlatform() { }
    public static int packFormat() { return 48; }

    public static void chunkExtras(net.minecraft.world.level.chunk.LevelChunk chunk, ClientLevel level, CompoundTag tag) {
        if (mc.basalt.client.BasaltClient.PLATFORM != null) mc.basalt.client.BasaltClient.PLATFORM.saveDownloadedChunkData(chunk, level, tag);
    }

    public static int mapId(net.minecraft.network.protocol.game.ClientboundMapItemDataPacket packet) { return packet.mapId().id(); }

    public static CompoundTag mapData(ClientLevel level, int id) {
        var map = level.getMapData(new net.minecraft.world.level.saveddata.maps.MapId(id));
        return map == null ? null : map.save(new CompoundTag(), level.registryAccess());
    }

    public static <T> T require(com.mojang.serialization.DataResult<T> result) { return result.getOrThrow(); }

    public static RegionFile region(Path path, Path directory) throws IOException {
        return new RegionFile(new RegionStorageInfo("Basalt download", net.minecraft.world.level.Level.OVERWORLD, "download"),
                path, directory, true);
    }

    public static CompoundTag blockEntity(BlockEntity block, ClientLevel level) {
        return block.saveWithFullMetadata(level.registryAccess());
    }

    public static CompoundTag receivedBlockEntity(BlockEntity block, ClientLevel level) {
        return block.getUpdateTag(level.registryAccess());
    }

    public static CompoundTag item(Slot slot, ClientLevel level) {
        return (CompoundTag) slot.getItem().save(level.registryAccess());
    }
}
