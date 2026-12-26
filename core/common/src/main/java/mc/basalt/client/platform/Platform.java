package mc.basalt.client.platform;

import net.minecraft.client.KeyMapping;

import java.nio.file.Path;
import java.util.List;

/**
 * 加载器抽象层：Fabric / NeoForge 各自实现。
 * common 代码只通过此接口接触加载器专属功能。
 */
public interface Platform {
    String getLoaderName();

    String getModVersion();

    Path getGameDir();

    void registerKeyMapping(KeyMapping mapping);

    /** Public loader metadata exposed to the AI as read-only client knowledge. */
    default List<ModInfo> getLoadedMods() {
        return List.of();
    }

    /** Persist only loader attachments already present in a downloaded client chunk. */
    default void saveDownloadedChunkData(net.minecraft.world.level.chunk.LevelChunk chunk,
                                         net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.nbt.CompoundTag tag) { }

    record ModInfo(String id, String name, String version, String description) {}
}
