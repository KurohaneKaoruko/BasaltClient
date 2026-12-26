package mc.basalt.client.system.modules.ai;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/** World-independent directory with immutable definitions shared by script validation and native task forms. */
public final class AIScriptCatalog {
    public record Text(String zh, String en) {
        public Text {
            if (zh == null || zh.isBlank() || en == null || en.isBlank()) throw new IllegalArgumentException("Missing script translation");
        }
        public String get(boolean chinese) { return chinese ? zh : en; }
    }

    public record IntParameter(String key, Text name, Text help, Text unit, int minimum, int maximum, int defaultValue) {
        public IntParameter {
            Objects.requireNonNull(key); Objects.requireNonNull(name); Objects.requireNonNull(help); Objects.requireNonNull(unit);
            if (minimum > maximum || defaultValue < minimum || defaultValue > maximum) throw new IllegalArgumentException("Invalid script parameter bounds");
        }
        public String label(boolean chinese) { return name.get(chinese) + " · " + minimum + "–" + maximum + " " + unit.get(chinese); }
        public String hint(boolean chinese) { return help.get(chinese) + (chinese ? " 默认：" : " Default: ") + defaultValue; }
        public int validate(int value) {
            if (value < minimum || value > maximum) throw new IllegalArgumentException(label(true) + " / " + label(false));
            return value;
        }
        public int parse(String value) {
            try { return validate(Integer.parseInt(value == null ? "" : value.strip())); }
            catch (NumberFormatException invalid) { throw new IllegalArgumentException(label(true) + "；请输入整数 / Enter an integer: " + label(false)); }
        }
    }

    public record Values(int radius, int limit, int seconds) { }

    public record Definition(String kind, Text name, Text help, Text safety, List<IntParameter> parameters,
                             boolean requiresMiningSettings, boolean legacy) {
        public Definition {
            if (kind == null || !kind.matches("[a-z][a-z0-9_]*")) throw new IllegalArgumentException("Invalid script kind");
            Objects.requireNonNull(name); Objects.requireNonNull(help); Objects.requireNonNull(safety);
            parameters = List.copyOf(parameters);
            if (parameters.size() != 3 || parameters.stream().map(IntParameter::key).distinct().count() != 3
                    || !parameters.stream().map(IntParameter::key).toList().containsAll(List.of("radius", "limit", "seconds")))
                throw new IllegalArgumentException("Scripts must define radius, limit and seconds exactly once");
        }
        public IntParameter parameter(String key) {
            return parameters.stream().filter(parameter -> parameter.key().equals(key)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Unknown script parameter: " + key));
        }
        public Values validate(int radius, int limit, int seconds) {
            return new Values(parameter("radius").validate(radius), parameter("limit").validate(limit), parameter("seconds").validate(seconds));
        }
        public Values parse(Map<String, String> values) {
            return new Values(parameter("radius").parse(values.get("radius")), parameter("limit").parse(values.get("limit")), parameter("seconds").parse(values.get("seconds")));
        }
        public Map<String, String> defaults() {
            Map<String, String> values = new LinkedHashMap<>();
            parameters.forEach(parameter -> values.put(parameter.key(), Integer.toString(parameter.defaultValue())));
            return Collections.unmodifiableMap(values);
        }
    }

    private static final Text BLOCKS = text("格", "blocks"), SECONDS = text("秒", "seconds");
    private static final Text LOCAL_SAFETY = text("危险、路径变化或时间/动作预算用尽会停止；不调用模型，不自动恢复旧任务。",
            "Stops for danger, changed routes, or time/action budgets. No model requests or automatic restoration of old tasks.");
    private static final List<Definition> REGISTERED = List.of(
            new Definition("mine_selected", text("自动搜矿与存储", "Mine & store"),
                    text("多选矿物并设置基地。在范围内探索安全的天然地形，满包返航存矿，再回工作点继续。",
                            "Choose ores and a base. Explore safe natural terrain, return to store cargo when full, then resume work."),
                    text("会改动地形并操作基地箱子；只在获准的区域使用。保留工具与食物，不丢弃物品；危险或回程受阻即停止。",
                            "Changes terrain and uses base chests; use only where permitted. Keeps supplies, never drops items, and stops for danger or blocked return routes."),
                    List.of(radius(8, 256, 64, true), quantity(text("矿石上限", "Ore limit"), text("块", "blocks"), 4096, 256,
                                    text("确认采集后计数；到达上限后返航存放。", "Counts confirmed ore breaks; returns to store cargo at the limit.")),
                            seconds(86400, 3600, true)), true, false),
            new Definition("chop_trees", text("自动砍树", "Chop trees"),
                    text("从所选角色的快捷栏选斧，沿安全路线接近有天然树叶的树干，从下往上砍伐并拾取附近掉落物。",
                            "Choose an axe from this character's hotbar, approach visible leafy trunks safely, chop from the bottom up and collect nearby drops."),
                    text("斧头剩余耐久需大于 5。只砍够得到的直立原木，不搭高、不挖路。树叶不能完全区分建筑和树木，请在林地使用。",
                            "Requires an axe with over 5 durability. Only reachable upright logs, no building or digging paths. Use in forests as leaves can also grow near buildings."),
                    List.of(radius(4, 12, 8, false), quantity(text("砍伐上限", "Log limit"), text("块", "logs"), 128, 16,
                            text("按确认砍掉的目标原木计数。模组连锁倒树只计直接砍伐的一块。", "Counts confirmed log targets. A modded tree felled in one cut counts once.")),
                            seconds(3600, 600, false)), false, false),
            new Definition("collect_items", text("拾取附近掉落物", "Collect dropped items"),
                    text("只拾取附近视线可见且有安全路径的物品，以真实背包新增数量确认进度；范围内没有可达物品即结束。",
                            "Collect nearby visible drops with a safe route. Progress uses real inventory gains; finishes when no reachable drops remain."),
                    LOCAL_SAFETY, List.of(radius(4, 12, 8, false), quantity(text("拾取目标", "Pickup target"), text("件", "items"), 4096, 16,
                            text("按背包新增件数计数；不保证其他玩家不会先捡走。", "Counts inventory gains; another player may collect the drops first.")), seconds(1800, 300, false)), false, false),
            new Definition("survey_area", text("周边巡查与返程", "Survey area & return"),
                    text("按固定顺序走访起点周围的安全巡查点，统计视线内不同的矿石与掉落物，然后返回起点附近。不可达的巡查点会跳过。",
                            "Visit safe waypoints around the start in a fixed order, count distinct visible ores and drops, then return near the start. Skips unreachable waypoints."),
                    text("只走路与观察，不挖掘、不主动拾取、不操作背包。走过掉落物时仍可能被游戏自动吸入；有危险、返程受阻或预算用尽即原地停止。",
                            "Walks and observes only; no mining, pickup actions or inventory changes. Walking over drops can still trigger normal game pickup. Stops in place for danger, blocked return or exhausted budgets."),
                    List.of(radius(4, 12, 8, false), quantity(text("巡查点数量", "Survey waypoints"), text("个", "points"), 8, 4,
                                    text("每个点只巡查一次；记录每点最多 64 处可见矿石与 64 组掉落物。", "Visits each point once; records up to 64 visible ores and 64 dropped stacks per point.")),
                            seconds(1800, 300, false)), false, false),
            new Definition("defend_area", text("区域防守与清怪", "Defend area"),
                    text("在有限范围内寻找可安全处理的敌对生物，接近并攻击，达到数量后结束；不攻击玩家。",
                            "Finds hostile mobs in a bounded area, approaches and attacks them safely, then stops at the target count. Never attacks players."),
                    text("快捷栏需有耐久大于 5 的剑或斧。只处理常见僵尸、骷髅、蜘蛛等，附近有高危目标、旁人可能受伤或敌人过多时停止。",
                            "Requires a hotbar sword or axe with more than 5 durability. Stops for high-risk mobs, bystanders in sweep range or crowds."),
                    List.of(radius(6, 32, 12, false), quantity(text("击退目标", "Defeat target"), text("个", "mobs"), 64, 8,
                            text("只在攻击后观察到同一目标死亡时计数。", "Counts only observed deaths of the same mob after attacking.")), seconds(3600, 600, false)), false, false),
            new Definition("farm_crops", text("农田收获与补种", "Harvest and replant crops"),
                    text("寻找范围内成熟的小麦、胡萝卜、马铃薯和甜菜，安全收获后从快捷栏补种，保持农田循环。",
                            "Find mature wheat, carrots, potatoes and beetroot, harvest them safely, then replant from the hotbar to keep the farm running."),
                    text("只处理已加载且可到达的标准耕地作物；跳过缺种的作物，路径变化或出现危险时停止，不破坏箱子和其他方块。",
                            "Handles loaded, reachable vanilla crops on farmland. Skips crops without matching seeds and stops for unsafe paths or danger."),
                    List.of(radius(4, 32, 16, false), quantity(text("收获目标", "Harvest target"), text("株", "crops"), 256, 32,
                            text("每株必须确认收获并补种后才计数。", "Counts a crop only after harvest and replant are both confirmed.")), seconds(3600, 600, false)), false, false),
            new Definition("plant_crops", text("空地播种与补苗", "Sow empty farmland"),
                    text("只在空耕地播种。优先匹配相邻作物，跳过混种边界和缺种地块。周围无作物时优先使用手持种子，再按快捷栏顺序选择。",
                            "Plant empty farmland only. Match adjacent crops, skip mixed rows or missing seeds, then prefer the held seed or first hotbar seed for isolated plots."),
                    text("支持小麦、胡萝卜、马铃薯和甜菜。消耗快捷栏种子，不收获、不锄地。", "Uses wheat, carrot, potato or beetroot seeds from the hotbar. No harvesting or tilling."),
                    List.of(radius(4, 32, 12, false), quantity(text("播种目标", "Planting target"), text("株", "plants"), 256, 16,
                            text("确认原位出现对应幼苗后计数。", "Counts matching seedlings confirmed on the intended plots.")), seconds(3600, 600, false)), false, false),
            new Definition("watch_drops", text("定点守候与拾取", "Watch drops & return"),
                    text("在起点等待分批出现的掉落物，沿安全路线拾取。附近清空或达到目标后返回守候点。",
                            "Wait for batches of visible drops. Follow safe routes to collect them, returning between batches and at the target count."),
                    LOCAL_SAFETY, List.of(radius(4, 12, 8, false), quantity(text("拾取目标", "Pickup target"), text("件", "items"), 4096, 64,
                            text("按背包新增计数，暂停期间不计入。", "Counts inventory gains outside pauses.")), seconds(3600, 600, false)), false, false),
            new Definition("mine_ores", text("采集可见矿石（兼容）", "Visible ores (legacy)"),
                    text("兼容旧任务入口：只采集附近可见且可安全接近的矿石，不主动挖路或使用箱子。",
                            "Legacy entrypoint: mine only nearby visible, safely reachable ores; no excavation or chest use."),
                    LOCAL_SAFETY, List.of(radius(4, 12, 8, false), quantity(text("矿石上限", "Ore limit"), text("块", "blocks"), 64, 16,
                            text("只计数经新观察确认消失的矿石。", "Counts only ore breaks confirmed by a fresh observation.")), seconds(1800, 300, false)), false, true)
    );
    private static final Map<String, Definition> BY_KIND = new LinkedHashMap<>();
    private static final Map<String, Function<AIScriptTask.Config, AIStationScript>> STATIONS = new LinkedHashMap<>();
    static {
        for (Definition definition : REGISTERED) {
            if (BY_KIND.putIfAbsent(definition.kind(), definition) != null) throw new IllegalStateException("Duplicate script kind");
        }
    }
    private AIScriptCatalog() { }

    public static synchronized void registerStation(Definition definition, Function<AIScriptTask.Config, AIStationScript> factory) {
        Objects.requireNonNull(factory);
        if (definition.legacy() || definition.requiresMiningSettings() || BY_KIND.containsKey(definition.kind()))
            throw new IllegalArgumentException("Invalid or duplicate station script: " + definition.kind());
        STATIONS.put(definition.kind(), factory);
        BY_KIND.put(definition.kind(), definition);
    }
    static synchronized boolean isStation(String kind) { return STATIONS.containsKey(kind); }
    static synchronized AIStationScript.Run station(AIScriptTask.Config config) {
        var factory = STATIONS.get(config.kind());
        return factory == null ? null : new AIStationScript.Run(config, Objects.requireNonNull(factory.apply(config)));
    }
    public static synchronized List<Definition> all() { return BY_KIND.values().stream().filter(d -> !d.legacy()).toList(); }
    public static synchronized List<Definition> registered() { return List.copyOf(BY_KIND.values()); }
    public static synchronized Definition require(String kind) {
        Definition definition = BY_KIND.get(kind);
        if (definition == null) throw new IllegalArgumentException("未知固定任务 / Unknown fixed task: " + kind);
        return definition;
    }

    private static IntParameter radius(int minimum, int maximum, int value, boolean base) {
        return new IntParameter("radius", text("活动半径", "Work radius"), base
                ? text("以明确设置的基地为中心，不读取未加载区块。", "Centered on the configured base; never reads unloaded chunks.")
                : text("以所选角色启动任务的位置为中心，不读取未加载区块。", "Centered on the selected character's starting position; never reads unloaded chunks."), BLOCKS, minimum, maximum, value);
    }
    private static IntParameter quantity(Text label, Text unit, int maximum, int value, Text help) {
        return new IntParameter("limit", label, help, unit, 1, maximum, value);
    }
    private static IntParameter seconds(int maximum, int value, boolean returning) {
        return new IntParameter("seconds", text("时间上限", "Time limit"), returning
                ? text("工作时间上限；另留受限返航时间。", "Work budget; an additional bounded return grace applies.")
                : text("包括行走与观察；到时原地停止，不保证完成返程。", "Includes walking and observation; stops in place when time expires, even before returning."), SECONDS, 30, maximum, value);
    }
    private static Text text(String zh, String en) { return new Text(zh, en); }
}
