package mc.basalt.client.worlddownload;

import com.mojang.serialization.Codec;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.phys.AABB;

import java.util.Map;

/** Called on the client thread. Only detached NBT crosses to the writer. */
public final class DownloadSnapshot {
    private static final Codec<PalettedContainer<BlockState>> BLOCKS = PalettedContainer.codecRW(
            Block.BLOCK_STATE_REGISTRY, BlockState.CODEC, PalettedContainer.Strategy.SECTION_STATES, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
    private static final java.util.Set<Class<?>> FAILED_SERIALIZERS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private DownloadSnapshot() { }

    public record Chunk(String dimension, int x, int z, CompoundTag terrain, CompoundTag entities) { }

    public static Chunk chunk(ClientLevel level, LevelChunk chunk, boolean includeEntities,
                              Map<BlockPos, CompoundTag> received, Map<BlockPos, CompoundTag> inventories) {
        Registry<Biome> biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        Codec<PalettedContainerRO<Holder<Biome>>> biomeCodec = PalettedContainer.codecRO(biomes.asHolderIdMap(),
                biomes.holderByNameCodec(), PalettedContainer.Strategy.SECTION_BIOMES, biomes.getHolderOrThrow(Biomes.PLAINS));
        CompoundTag terrain = NbtUtils.addCurrentDataVersion(new CompoundTag());
        terrain.putInt("xPos", chunk.getPos().x);
        terrain.putInt("zPos", chunk.getPos().z);
        terrain.putInt("yPos", chunk.getMinSection());
        terrain.putString("Status", "minecraft:full");
        terrain.putLong("LastUpdate", level.getGameTime());
        terrain.putLong("InhabitedTime", chunk.getInhabitedTime());
        // A server light engine rebuilds light from the saved blocks on first singleplayer load.
        terrain.putBoolean("isLightOn", false);
        ListTag sections = new ListTag();
        LevelChunkSection[] source = chunk.getSections();
        for (int i = 0; i < source.length; i++) {
            CompoundTag section = new CompoundTag();
            section.putByte("Y", (byte) (chunk.getMinSection() + i));
            section.put("block_states", DownloadPlatform.require(BLOCKS.encodeStart(NbtOps.INSTANCE, source[i].getStates())));
            section.put("biomes", DownloadPlatform.require(biomeCodec.encodeStart(NbtOps.INSTANCE, source[i].getBiomes())));
            sections.add(section);
        }
        terrain.put("sections", sections);
        CompoundTag heightmaps = new CompoundTag();
        for (var entry : chunk.getHeightmaps()) {
            heightmaps.put(entry.getKey().getSerializationKey(), new LongArrayTag(entry.getValue().getRawData().clone()));
        }
        terrain.put("Heightmaps", heightmaps);
        ListTag blocks = new ListTag();
        for (BlockEntity block : chunk.getBlockEntities().values()) {
            CompoundTag raw = received.get(block.getBlockPos());
            CompoundTag tag = blockEntity(block, level, raw);
            if (raw != null && raw.getString("id").equals(tag.getString("id"))) {
                CompoundTag serialized = tag;
                tag = raw.copy().merge(serialized);
                if (raw.contains("Items", 9)) {
                    tag.put("Items", raw.getList("Items", 10).copy());
                    tag.putBoolean("basalt:observed_inventory", true);
                }
            }
            tag.putString("id", net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(block.getType()).toString());
            tag.putInt("x", block.getBlockPos().getX());
            tag.putInt("y", block.getBlockPos().getY());
            tag.putInt("z", block.getBlockPos().getZ());
            CompoundTag inventory = inventories.get(block.getBlockPos());
            if (inventory != null && inventory.getBoolean("basalt:inventory_invalidated")) tag.putBoolean("basalt:inventory_invalidated", true);
            else if (inventory != null && inventory.getString("id").equals(tag.getString("id"))) {
                tag.put("Items", inventory.getList("Items", 10).copy());
                tag.putBoolean("basalt:observed_inventory", true);
            }
            blocks.add(tag.copy());
        }
        terrain.put("block_entities", blocks);
        terrain.put("block_ticks", new ListTag());
        terrain.put("fluid_ticks", new ListTag());
        terrain.put("PostProcessing", new ListTag());
        CompoundTag structures = new CompoundTag();
        structures.put("starts", new CompoundTag());
        structures.put("References", new CompoundTag());
        terrain.put("structures", structures);
        try { DownloadPlatform.chunkExtras(chunk, level, terrain); }
        catch (RuntimeException error) { warnSerializer(chunk.getClass(), error); }

        CompoundTag entityData = NbtUtils.addCurrentDataVersion(new CompoundTag());
        entityData.putIntArray("Position", new int[] {chunk.getPos().x, chunk.getPos().z});
        ListTag entities = new ListTag();
        if (includeEntities) {
            AABB bounds = new AABB(chunk.getPos().getMinBlockX(), level.getMinBuildHeight(), chunk.getPos().getMinBlockZ(),
                    chunk.getPos().getMaxBlockX() + 1, level.getMaxBuildHeight(), chunk.getPos().getMaxBlockZ() + 1);
            for (Entity entity : level.getEntities((Entity) null, bounds, e -> !(e instanceof Player) && !e.isRemoved() && !e.isPassenger() && e.getId() >= 0)) {
                if (!entity.chunkPosition().equals(chunk.getPos())) continue;
                CompoundTag tag = new CompoundTag();
                try { if (entity.save(tag)) entities.add(tag); }
                catch (RuntimeException error) { warnSerializer(entity.getClass(), error); }
            }
        }
        entityData.put("Entities", entities);
        return new Chunk(level.dimension().location().toString(), chunk.getPos().x, chunk.getPos().z, terrain.copy(), entityData.copy());
    }

    public static CompoundTag player(Player player) {
        CompoundTag tag = player.saveWithoutId(new CompoundTag());
        tag.putString("Dimension", player.level().dimension().location().toString());
        return NbtUtils.addCurrentDataVersion(tag.copy());
    }

    private static CompoundTag blockEntity(BlockEntity block, ClientLevel level, CompoundTag received) {
        try { return DownloadPlatform.blockEntity(block, level); }
        catch (RuntimeException error) {
            warnSerializer(block.getClass(), error);
            CompoundTag fallback = received == null ? new CompoundTag() : received.copy();
            if (received == null) {
                try { fallback.merge(DownloadPlatform.receivedBlockEntity(block, level)); }
                catch (RuntimeException ignored) { }
            }
            fallback.putString("id", net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(block.getType()).toString());
            return fallback;
        }
    }

    private static void warnSerializer(Class<?> type, RuntimeException error) {
        if (FAILED_SERIALIZERS.add(type)) {
            mc.basalt.client.BasaltClient.LOG.warn("World download cannot serialize all client data for {}; retaining received NBT where available", type.getName(), error);
            mc.basalt.client.ui.notifications.NotificationManager.warn(mc.basalt.client.ui.theme.Lang.get("世界下载", "World download"),
                    mc.basalt.client.ui.theme.Lang.get("部分模组数据无法序列化，已保留可用数据，详见日志。", "Some mod data could not be serialized. Available data was retained; see the log."));
        }
    }

    public static CompoundTag level(Minecraft client, String name, CompoundTag dimensions, CompoundTag player) {
        ClientLevel level = client.level;
        CompoundTag data = NbtUtils.addCurrentDataVersion(new CompoundTag());
        var version = net.minecraft.SharedConstants.getCurrentVersion();
        CompoundTag versionTag = new CompoundTag();
        versionTag.putString("Name", version.getName());
        versionTag.putInt("Id", version.getDataVersion().getVersion());
        versionTag.putString("Series", version.getDataVersion().getSeries());
        versionTag.putBoolean("Snapshot", !version.isStable());
        data.put("Version", versionTag);
        data.putInt("version", 19133);
        data.putString("LevelName", name);
        data.putLong("LastPlayed", System.currentTimeMillis());
        data.putLong("Time", level.getGameTime());
        data.putLong("DayTime", level.getDayTime());
        data.putBoolean("raining", level.isRaining());
        data.putBoolean("thundering", level.isThundering());
        data.putInt("rainTime", 6000);
        data.putInt("thunderTime", 6000);
        data.putBoolean("initialized", true);
        data.putBoolean("allowCommands", true);
        data.putBoolean("hardcore", false);
        data.putBoolean("WasModded", true);
        data.putByte("Difficulty", (byte) level.getDifficulty().getId());
        int mode = client.gameMode == null ? 0 : client.gameMode.getPlayerMode().getId();
        data.putInt("GameType", mode);
        if (player != null) {
            player.putInt("playerGameType", mode);
            data.put("Player", player);
        }
        BlockPos spawn = client.player.blockPosition();
        data.putInt("SpawnX", spawn.getX());
        data.putInt("SpawnY", spawn.getY());
        data.putInt("SpawnZ", spawn.getZ());
        data.putFloat("SpawnAngle", client.player.getYRot());
        data.putDouble("BorderCenterX", level.getWorldBorder().getCenterX());
        data.putDouble("BorderCenterZ", level.getWorldBorder().getCenterZ());
        data.putDouble("BorderSize", level.getWorldBorder().getSize());
        CompoundTag rules = new GameRules().createTag();
        rules.putString("spawnChunkRadius", "0");
        data.put("GameRules", rules);
        CompoundTag dragon = new CompoundTag();
        // Unknown server fight state must not regenerate a portal over downloaded terrain.
        dragon.putBoolean("NeedsStateScanning", false);
        dragon.putBoolean("DragonKilled", true);
        dragon.putBoolean("PreviouslyKilled", true);
        dragon.putBoolean("IsRespawning", false);
        dragon.put("Gateways", new ListTag());
        data.put("DragonFight", dragon);
        CompoundTag generation = new CompoundTag();
        // The server seed is not transmitted. Unvisited areas deliberately generate empty chunks.
        generation.putLong("seed", 0);
        generation.putBoolean("generate_features", false);
        generation.putBoolean("bonus_chest", false);
        generation.put("dimensions", dimensions.copy());
        data.put("WorldGenSettings", generation);
        CompoundTag packs = new CompoundTag();
        ListTag enabled = new ListTag();
        enabled.add(StringTag.valueOf("vanilla"));
        enabled.add(StringTag.valueOf("file/basalt_download"));
        packs.put("Enabled", enabled);
        packs.put("Disabled", new ListTag());
        data.put("DataPacks", packs);
        ListTag features = new ListTag();
        for (var feature : net.minecraft.world.flag.FeatureFlags.REGISTRY.toNames(level.enabledFeatures())) features.add(StringTag.valueOf(feature.toString()));
        data.put("enabled_features", features);
        CompoundTag root = new CompoundTag();
        root.put("Data", data);
        return root;
    }
}
