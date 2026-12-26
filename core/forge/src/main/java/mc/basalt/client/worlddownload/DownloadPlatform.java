package mc.basalt.client.worlddownload;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.storage.RegionFile;

import java.io.IOException;
import java.nio.file.Path;

public final class DownloadPlatform {
    private DownloadPlatform() { }
    public static int packFormat() { return 15; }

    public static void chunkExtras(net.minecraft.world.level.chunk.LevelChunk chunk, ClientLevel level, CompoundTag tag) {
        var capabilities = chunk.writeCapsToNBT();
        if (capabilities != null) tag.put("ForgeCaps", capabilities);
    }

    public static int mapId(net.minecraft.network.protocol.game.ClientboundMapItemDataPacket packet) { return packet.getMapId(); }

    public static CompoundTag mapData(ClientLevel level, int id) {
        var map = level.getMapData("map_" + id);
        return map == null ? null : map.save(new CompoundTag());
    }

    public static <T> T require(com.mojang.serialization.DataResult<T> result) {
        return result.getOrThrow(false, message -> { });
    }

    public static RegionFile region(Path path, Path directory) throws IOException {
        return new RegionFile(path, directory, true);
    }

    public static CompoundTag blockEntity(BlockEntity block, ClientLevel level) {
        return block.saveWithFullMetadata();
    }

    public static CompoundTag receivedBlockEntity(BlockEntity block, ClientLevel level) {
        return block.getUpdateTag();
    }

    public static CompoundTag item(Slot slot, ClientLevel level) {
        return slot.getItem().save(new CompoundTag());
    }
}
