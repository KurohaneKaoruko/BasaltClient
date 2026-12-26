package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashSet;
import java.util.Set;

/** Explicit, bounded permission to excavate and store cargo for one AI player. */
public record AIMiningSettings(Set<String> ores, String dimension, int baseX, int baseY, int baseZ,
                               int storageRadius, int minY, int maxY) {
    public AIMiningSettings {
        if (ores == null || ores.isEmpty() || ores.size() > 64) throw new IllegalArgumentException("请选择 1–64 种目标矿物。");
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String id : ores) normalized.add(identifier(id));
        ores = Set.copyOf(normalized);
        dimension = identifier(dimension);
        if (Math.abs((long) baseX) > 29_999_000 || Math.abs((long) baseZ) > 29_999_000
                || baseY < -2048 || baseY > 2048 || minY < -2048 || maxY > 2048 || minY > maxY
                || baseY < minY || baseY > maxY || storageRadius < 2 || storageRadius > 16) {
            throw new IllegalArgumentException("基地须位于工作高度内；存储搜索半径 2–16 格，高度范围 -2048–2048。");
        }
    }

    public Vec3 base() { return new Vec3(baseX + 0.5, baseY, baseZ + 0.5); }
    public BlockPos baseBlock() { return new BlockPos(baseX, baseY, baseZ); }
    public boolean inside(Vec3 at, double radius) {
        double x = at.x - base().x, z = at.z - base().z;
        return x * x + z * z <= radius * radius && at.y >= minY && at.y < maxY + 1.0;
    }
    public boolean storage(BlockPos at) {
        long x = (long) at.getX() - baseX, z = (long) at.getZ() - baseZ;
        return x * x + z * z <= storageRadius * storageRadius && Math.abs(at.getY() - baseY) <= 4;
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        JsonArray selected = new JsonArray(); ores.stream().sorted().forEach(selected::add); json.add("ores", selected);
        json.addProperty("dimension", dimension); json.addProperty("baseX", baseX);
        json.addProperty("baseY", baseY); json.addProperty("baseZ", baseZ);
        json.addProperty("storageRadius", storageRadius); json.addProperty("minY", minY); json.addProperty("maxY", maxY);
        return json;
    }

    public static AIMiningSettings fromJson(JsonObject json) {
        if (json == null || !json.keySet().equals(Set.of("ores", "dimension", "baseX", "baseY", "baseZ", "storageRadius", "minY", "maxY"))
                || !json.get("ores").isJsonArray() || json.getAsJsonArray("ores").size() > 64) {
            throw new IllegalArgumentException("采矿设置字段无效。");
        }
        LinkedHashSet<String> ores = new LinkedHashSet<>();
        for (JsonElement entry : json.getAsJsonArray("ores")) {
            if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("矿物 ID 无效。");
            ores.add(entry.getAsString());
        }
        if (!json.get("dimension").isJsonPrimitive() || !json.getAsJsonPrimitive("dimension").isString()) throw new IllegalArgumentException("维度无效。");
        return new AIMiningSettings(ores, json.get("dimension").getAsString(), integer(json, "baseX"), integer(json, "baseY"),
                integer(json, "baseZ"), integer(json, "storageRadius"), integer(json, "minY"), integer(json, "maxY"));
    }

    static int integer(JsonObject json, String key) {
        JsonElement value = json.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()
                || !value.getAsString().matches("-?(0|[1-9][0-9]{0,8})")) throw new IllegalArgumentException("请输入有效整数：" + key);
        return value.getAsInt();
    }

    private static String identifier(String id) {
        if (id == null || id.length() > 256 || !id.matches("[a-z0-9_.-]+:[a-z0-9/._-]+")) throw new IllegalArgumentException("请使用完整的模组 ID:名称。");
        return ResourceLocation.parse(id).toString();
    }
}
