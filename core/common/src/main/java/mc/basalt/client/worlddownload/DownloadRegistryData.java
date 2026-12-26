package mc.basalt.client.worlddownload;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;

import java.util.LinkedHashMap;
import java.util.Map;

/** A small datapack restores the server's synchronized dimension types and biomes. */
public final class DownloadRegistryData {
    private final CompoundTag dimensions = new CompoundTag();
    private final Map<String, JsonElement> files = new LinkedHashMap<>();
    private int revision;

    public DownloadRegistryData(ClientLevel level) {
        JsonObject description = new JsonObject();
        description.addProperty("pack_format", DownloadPlatform.packFormat());
        description.addProperty("description", "Basalt downloaded dimensions and biomes; unvisited chunks are empty");
        JsonObject pack = new JsonObject();
        pack.add("pack", description);
        files.put("pack.mcmeta", pack);
        Registry<DimensionType> types = level.registryAccess().registryOrThrow(Registries.DIMENSION_TYPE);
        types.entrySet().forEach(entry -> files.put(resourcePath("dimension_type", entry.getKey().location().toString()),
                DownloadPlatform.require(DimensionType.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, entry.getValue()))));
        var ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        level.registryAccess().registryOrThrow(Registries.BIOME).entrySet().forEach(entry -> files.put(
                resourcePath("worldgen/biome", entry.getKey().location().toString()),
                DownloadPlatform.require(Biome.DIRECT_CODEC.encodeStart(ops, entry.getValue()))));
        add("minecraft:overworld", BuiltinDimensionTypes.OVERWORLD.location().toString());
        add("minecraft:the_nether", BuiltinDimensionTypes.NETHER.location().toString());
        add("minecraft:the_end", BuiltinDimensionTypes.END.location().toString());
        visit(level);
    }

    public void visit(ClientLevel level) {
        String type = level.dimensionTypeRegistration().unwrapKey().orElseThrow().location().toString();
        add(level.dimension().location().toString(), type);
    }

    private void add(String id, String type) {
        if (dimensions.contains(id) && dimensions.getCompound(id).getString("type").equals(type)) return;
        revision++;
        CompoundTag settings = new CompoundTag();
        settings.putString("biome", "minecraft:plains");
        settings.put("layers", new ListTag());
        settings.put("structure_overrides", new ListTag());
        settings.putBoolean("lakes", false);
        settings.putBoolean("features", false);
        CompoundTag generator = new CompoundTag();
        generator.putString("type", "minecraft:flat");
        generator.put("settings", settings);
        CompoundTag dimension = new CompoundTag();
        dimension.putString("type", type);
        dimension.put("generator", generator);
        dimensions.put(id, dimension);
        JsonObject jsonSettings = new JsonObject();
        jsonSettings.addProperty("biome", "minecraft:plains");
        jsonSettings.add("layers", new com.google.gson.JsonArray());
        jsonSettings.add("structure_overrides", new com.google.gson.JsonArray());
        jsonSettings.addProperty("lakes", false);
        jsonSettings.addProperty("features", false);
        JsonObject jsonGenerator = new JsonObject();
        jsonGenerator.addProperty("type", "minecraft:flat");
        jsonGenerator.add("settings", jsonSettings);
        JsonObject json = new JsonObject();
        json.addProperty("type", type);
        json.add("generator", jsonGenerator);
        files.put(resourcePath("dimension", id), json);
    }

    private static String resourcePath(String kind, String id) {
        // Reuse the strict validation, including rejection of parent-directory segments.
        DownloadPaths.dimension(java.nio.file.Path.of("root"), id);
        String[] parts = id.split(":", 2);
        return "data/" + parts[0] + "/" + kind + "/" + parts[1] + ".json";
    }

    public CompoundTag dimensions() { return dimensions.copy(); }
    public Map<String, JsonElement> files() { return Map.copyOf(files); }
    public int revision() { return revision; }
}
