package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Shared, explicit public-field allowlist for the planner, panel, and loopback control API. */
final class AIControlGameAccess {
    static final int MAX_LOADED_ENTITIES = 128;
    static final int MAX_KNOWN_RECIPES = 64;
    static final List<String> FIELDS = List.of("metadata", "world", "player", "inventory", "equipment",
            "crosshair", "entities", "weather", "recipes");
    static final List<String> DEFAULT_FIELDS = List.of("world", "player", "inventory", "equipment",
            "crosshair", "entities", "weather");
    private static final Map<String, String> LABELS;

    static {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("metadata", "Minecraft/加载器版本与已加载 MOD");
        labels.put("world", "维度、群系与世界时间");
        labels.put("player", "玩家位置、生命、饥饿、经验、状态效果与游戏模式");
        labels.put("inventory", "快捷栏与普通背包");
        labels.put("equipment", "护甲、主手与副手");
        labels.put("crosshair", "准星方块与实体目标");
        labels.put("entities", "附近敌对生物与掉落物；完全模式包含有界的客户端已加载实体");
        labels.put("weather", "当前天气");
        labels.put("recipes", "客户端已解锁且受支持的背包配方");
        LABELS = Map.copyOf(labels);
    }

    private AIControlGameAccess() { }

    static Scope defaults() { return new Scope("limited", DEFAULT_FIELDS); }

    static Scope parse(String mode, List<String> fields) {
        if ("all".equals(mode)) return new Scope("all", FIELDS);
        if (!"limited".equals(mode) || fields == null || fields.size() > FIELDS.size()) {
            throw new IllegalArgumentException("Invalid game access scope");
        }
        LinkedHashSet<String> selected = new LinkedHashSet<>();
        for (String field : fields) {
            if (!FIELDS.contains(field) || !selected.add(field)) {
                throw new IllegalArgumentException("Invalid game access field");
            }
        }
        return new Scope("limited", List.copyOf(selected));
    }

    static Scope restore(JsonObject config) {
        if (config == null || !config.has("gameAccess")) return defaults();
        try {
            JsonObject access = config.getAsJsonObject("gameAccess");
            String mode = access.get("mode").getAsString();
            if ("all".equals(mode)) return parse("all", List.of());
            if (!access.has("fields") || !access.get("fields").isJsonArray()) return defaults();
            List<String> fields = new ArrayList<>();
            access.getAsJsonArray("fields").forEach(value -> {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                    throw new IllegalArgumentException("Invalid game access field");
                }
                fields.add(value.getAsString());
            });
            return parse(mode, fields);
        } catch (RuntimeException invalid) {
            return defaults();
        }
    }

    static JsonObject project(JsonObject source, Scope scope, boolean fullClientState) {
        JsonObject result = new JsonObject();
        copy(source, result, "available");
        if (scope.fields.contains("metadata")) copy(source, result, "minecraftVersion", "loader", "mods");
        if (scope.fields.contains("world")) copy(source, result, "dimension", "biome", "dayTime");
        if (scope.fields.contains("player")) copy(source, result, "x", "y", "z", "health", "maxHealth",
                "food", "air", "experienceTotal", "experienceProgress", "experienceLevel", "yaw", "pitch",
                "onGround", "mode", "gameMode", "effects", "selectedHotbarSlot", "attackCooldown");
        if (scope.fields.contains("inventory")) copy(source, result, "selectedHotbarSlot", "hotbar", "inventory");
        if (scope.fields.contains("equipment")) copy(source, result, "armor", "hands");
        if (scope.fields.contains("crosshair")) copy(source, result, "crosshairBlock", "crosshairBlockPosition",
                "crosshairEntity");
        if (scope.fields.contains("entities")) {
            copy(source, result, "nearbyEnemies", "nearbyItems", "nearbyEnemiesTruncated", "nearbyItemsTruncated");
            if (fullClientState) copy(source, result, "loadedEntities", "loadedEntityCountLowerBound", "entitiesTruncated");
        }
        if (scope.fields.contains("weather")) copy(source, result, "raining", "thundering");
        if (scope.fields.contains("recipes")) copy(source, result, "knownRecipes", "knownRecipeCountLowerBound", "recipesTruncated");
        return result;
    }

    static JsonObject publicConfig(Scope scope) {
        JsonObject result = new JsonObject();
        result.addProperty("mode", scope.mode);
        com.google.gson.JsonArray fields = new com.google.gson.JsonArray();
        scope.fields.forEach(fields::add);
        result.add("fields", fields);
        return result;
    }

    static List<String> labels(Scope scope) {
        return scope.fields.stream().map(LABELS::get).toList();
    }

    static List<String> allLabels() { return FIELDS.stream().map(LABELS::get).toList(); }

    private static void copy(JsonObject source, JsonObject target, String... names) {
        for (String name : names) {
            if (source.has(name)) target.add(name, source.get(name).deepCopy());
        }
    }

    record Scope(String mode, List<String> fields) {
        Scope { fields = List.copyOf(fields); }
        boolean isAll() { return "all".equals(mode); }
    }
}
