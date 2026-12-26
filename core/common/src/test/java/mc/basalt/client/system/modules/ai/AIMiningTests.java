package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/** Pure routing/state checks and native stack-retention policy, independent of live game fixtures. */
public final class AIMiningTests {
    private static int checks;
    private static final Vec3 BASE = new Vec3(.5, 80, .5);
    private static final AIScriptTask.Target ORE = new AIScriptTask.Target(4, 80, 0, 0, "minecraft:iron_ore");
    private AIMiningTests() { }
    public static void main(String[] args) {
        settings(); routes(); fullCycle(); verification(); boundaries(); storagePolicy();
        System.out.println("AI mining expedition checks passed: " + checks);
    }
    private static AIMiningSettings settingsValue() {
        return new AIMiningSettings(Set.of("minecraft:iron_ore", "minecraft:coal_ore"), "minecraft:overworld", 0, 80, 0, 8, 0, 100);
    }
    private static void settings() {
        var settings = settingsValue();
        check(AIMiningSettings.fromJson(settings.toJson()).equals(settings), "Explicit multi-ore/base settings round trip");
        check(settings.ores().size() == 2 && settings.storage(new BlockPos(3, 80, 4)), "Selection and authorized base storage remain bounded");
        check(!settings.storage(new BlockPos(9, 80, 0)) && !settings.storage(new BlockPos(0, 85, 0)), "Remote chests are never authorized");
        check(settings.inside(new Vec3(.5, 1, .5), 16) && !settings.inside(new Vec3(17.5, 80, .5), 16), "Work height is independent from horizontal base radius");
        for (String key : new String[] {"baseX", "baseY", "baseZ", "minY", "maxY", "storageRadius"}) {
            for (Object bad : new Object[] {"8", 2.5, Double.NaN}) {
                JsonObject invalid = settings.toJson();
                if (bad instanceof String text) invalid.addProperty(key, text); else invalid.addProperty(key, (Number) bad);
                rejects(() -> AIMiningSettings.fromJson(invalid), "Strict integer settings: " + key);
            }
        }
        JsonObject unknown = settings.toJson(); unknown.addProperty("code", "untrusted");
        rejects(() -> AIMiningSettings.fromJson(unknown), "No arbitrary extra instructions or code fields");
        rejects(() -> new AIMiningSettings(Set.of(), "minecraft:overworld", 0, 80, 0, 8, 0, 100), "At least one ore is required");
        rejects(() -> new AIMiningSettings(Set.of("../../ore"), "minecraft:overworld", 0, 80, 0, 8, 0, 100), "Only canonical registry identifiers are accepted");
        rejects(() -> new AIScriptTask.Config("mine_selected", 64, 256, 3600), "Excavation cannot start without explicit base settings");
        for (int radius : new int[] {8, 16, 64, 256}) {
            var config = new AIScriptTask.Config("mine_selected", radius, 4096, 86400, settings);
            check(config.expedition() && config.mining(), "Bounded long-running expeditions are separate from legacy pickup");
        }
        for (int radius : new int[] {0, 7, 257, Integer.MAX_VALUE})
            rejects(() -> new AIScriptTask.Config("mine_selected", radius, 4096, 3600, settings), "No unbounded exploration radius");
        try (var local = new AIControlService(null)) {
            check(!local.submitScript("mine_selected", 64, 128, 3600, settings.toJson()).get("ok").getAsBoolean(), "Expeditions never take over the foreground player");
        }
    }
    private static void routes() {
        var start = new AIControlPathfinder.Node(0, 80, 0); var goal = new AIControlPathfinder.Node(4, 80, 0);
        var bounds = new AIControlPathfinder.Bounds(0, 79, 0, 4, 83, 0);
        AIMiningRoute.Terrain tunnel = (x, y, z) -> y == 79 ? AIMiningRoute.Cell.SOLID
                : x == 2 && (y == 80 || y == 81) ? AIMiningRoute.Cell.DIG : AIMiningRoute.Cell.OPEN;
        check(!AIMiningRoute.find(start, goal, bounds, 100, false, tunnel).reached(), "Return routing cannot silently excavate");
        var dug = AIMiningRoute.find(start, goal, bounds, 100, true, tunnel);
        check(dug.reached() && dug.nodes().size() == 5, "Authorized excavation plans a body-and-head tunnel");
        check(dug.nodes().get(0).equals(start) && dug.nodes().get(4).equals(goal), "Routes preserve both real endpoints");
        check(!AIMiningRoute.find(start, goal, bounds, 1, true, tunnel).reached(), "A* stops at the explicit work budget");
        AIMiningRoute.Terrain hazard = (x, y, z) -> x == 2 ? AIMiningRoute.Cell.BLOCKED : tunnel.cell(x, y, z);
        check(!AIMiningRoute.find(start, goal, bounds, 100, true, hazard).reached(), "Lava, containers and unloaded cells remain impassable");
        for (int length = 1; length < 40; length++) {
            var end = new AIControlPathfinder.Node(length, 80, 0);
            var corridor = new AIControlPathfinder.Bounds(0, 79, 0, length, 82, 0);
            AtomicInteger reads = new AtomicInteger();
            var path = AIMiningRoute.find(start, end, corridor, 500, true, (x, y, z) -> {
                check(x >= 0 && x <= lengthValue(end) && y >= 79 && y <= 82 && z == 0, "World callback is never queried outside its snapshot bounds");
                reads.incrementAndGet(); return y == 79 ? AIMiningRoute.Cell.SOLID : AIMiningRoute.Cell.OPEN;
            });
            check(path.reached() && path.nodes().size() == length + 1 && reads.get() < (length + 1) * 5, "Open corridors have deterministic bounded paths and cached cell reads");
        }
    }
    private static int lengthValue(AIControlPathfinder.Node end) { return end.x(); }

    private static void boundaries() {
        var high = new AIControlPathfinder.Node(0, 82, 0);
        var low = new AIControlPathfinder.Node(3, 80, 0);
        var bounds = new AIControlPathfinder.Bounds(0, 79, 0, 3, 85, 0);
        AIMiningRoute.Terrain stairs = (x, y, z) -> y < 82 - Math.min(2, x) ? AIMiningRoute.Cell.SOLID : AIMiningRoute.Cell.OPEN;
        check(AIMiningRoute.find(high, low, bounds, 100, false, stairs).reached(), "Existing descending stairs remain routable without excavation");
        check(AIMiningRoute.find(low, high, bounds, 100, false, stairs).reached(), "Return route can climb the same existing staircase");
        AIMiningRoute.Terrain closed = (x, y, z) -> x == 1 && y >= 81 ? AIMiningRoute.Cell.BLOCKED : stairs.cell(x, y, z);
        check(!AIMiningRoute.find(low, high, bounds, 100, false, closed).reached(), "Blocked return stairs are not traversed or excavated");
        for (String reason : new String[] {"All storage full", "Permission denied", "Low tool durability", "Lava next to ore", "Blocked return route"}) {
            var script = new AIScriptTask(new AIScriptTask.Config("mine_selected", 64, 32, 3600, settingsValue()));
            var stopped = script.next(AIScriptTask.Sample.blocked(reason));
            check(stopped.terminal() && !stopped.successful() && stopped.message().contains(reason), "Unsafe expedition observations preserve their explicit stop reason");
        }
        var supplies = new AIScriptTask(new AIScriptTask.Config("mine_selected", 64, 32, 3600, settingsValue()));
        check(supplies.next(observation("working", BASE, 0, true, null, null)).terminal(), "A full pack containing only retained supplies cannot loop through storage forever");
        var deposit = new AIScriptTask(new AIScriptTask.Config("mine_selected", 64, 32, 3600, settingsValue()));
        deposit.next(observation("at_base", BASE, 128, false, null, null)); deposit.actionFinished("wait");
        deposit.next(observation("working", BASE, 128, false, null, "script_deposit")); deposit.interrupted();
        deposit.next(observation("working", BASE, 64, false, null, "script_deposit"));
        check(deposit.toJson().get("deposited").getAsInt() == 0, "Interrupted or merely predicted transfers cannot increase confirmed storage progress");
    }
    private static AIScriptTask.Sample observation(String event, Vec3 position, int cargo, boolean full, AIScriptTask.Target target, String action) {
        return new AIScriptTask.Sample(AIScriptTask.State.READY, target,
                action == null ? null : AIScriptTask.action(action, 20, 0, 0, 4, 80, 0, 0, 0), cargo, "",
                new AIMiningTask.Report(event, position, cargo, full));
    }
    private static void fullCycle() {
        var script = new AIScriptTask(new AIScriptTask.Config("mine_selected", 64, 1, 3600, settingsValue()));
        check(!script.next(observation("at_base", BASE, 0, false, null, null)).terminal(), "Starting at base enters search, not a model planner");
        script.actionFinished("wait");
        script.next(observation("working", new Vec3(3.5, 80, .5), 0, false, ORE, "mine")); script.actionFinished("mine");
        check(script.request(BASE).mining().phase() == AIMiningTask.Phase.VERIFYING, "A sent mine must be verified before counting");
        var prediction = script.next(observation("broken", new Vec3(3.5, 80, .5), 0, false, null, null));
        check(prediction.action().ticks() >= 10 && script.toJson().get("mined").getAsInt() == 0, "Client prediction alone cannot count the selected ore");
        script.actionFinished("wait");
        var settling = script.next(observation("broken", new Vec3(3.5, 80, .5), 0, false, null, null));
        check(settling.action().ticks() >= 10 && script.toJson().get("mined").getAsInt() == 1, "Confirmed ore break waits for real drop pickup delay");
        script.actionFinished("wait");
        script.next(observation("working", new Vec3(3.5, 80, .5), 2048, true, null, "mine"));
        check(script.request(BASE).mining().phase() == AIMiningTask.Phase.RETURNING, "Inventory pressure returns instead of cancelling or discarding cargo");
        script.actionFinished("wait"); script.next(observation("at_base", BASE, 2048, true, null, null));
        script.actionFinished("wait");
        var chest = new AIScriptTask.Target(2, 80, 2, 0, "storage");
        var close = script.next(observation("chest_full", BASE, 2048, true, chest, "script_close"));
        check(close.action().type().equals("script_close") && script.request(BASE).mining().rejectedChests().contains(new BlockPos(2, 80, 2)), "Full chests are remembered and closed without withdrawing");
        script.actionFinished("script_close");
        script.next(observation("working", BASE, 2048, true, null, "script_deposit")); script.actionFinished("script_deposit");
        script.next(observation("stored", BASE, 0, false, null, null));
        check(script.toJson().get("deposited").getAsInt() == 2048 && script.request(BASE).mining().phase() == AIMiningTask.Phase.RESUMING, "Only observed inventory decrease counts as deposited cargo; then resume");
        script.actionFinished("wait"); script.next(observation("resumed", new Vec3(3.5, 80, .5), 0, false, null, null));
        check(script.request(BASE).mining().phase() == AIMiningTask.Phase.COLLECTING, "A full-pack return remembers unfinished ore drops");
        script.actionFinished("wait"); script.next(observation("drops_done", new Vec3(3.5, 80, .5), 1, false, null, null));
        check(script.returning(), "Ore quota triggers return only after gathering its drops");
        script.actionFinished("wait"); script.next(observation("at_base", BASE, 1, false, null, null));
        script.actionFinished("wait"); var done = script.next(observation("stored", BASE, 0, false, null, null));
        check(done.terminal() && done.successful(), "A completed quota finishes at base after storage, never at a remote mine");
    }
    private static void verification() {
        var script = new AIScriptTask(new AIScriptTask.Config("mine_selected", 64, 64, 3600, settingsValue()));
        script.next(observation("at_base", BASE, 0, false, null, null)); script.actionFinished("wait");
        script.next(observation("working", BASE, 0, false, ORE, "script_dig")); script.actionFinished("script_dig");
        for (int i = 0; i < 8; i++) {
            var waiting = script.next(observation("verifying", BASE, 0, false, null, null));
            check(!waiting.terminal() && waiting.action().type().equals("wait"), "Server rollback is only observed, never re-mined blindly"); script.actionFinished("wait");
        }
        check(script.next(observation("verifying", BASE, 0, false, null, null)).terminal() && script.toJson().get("mined").getAsInt() == 0, "Excavation is not counted as selected ore and verification times out");
        var budget = new AIScriptTask(new AIScriptTask.Config("mine_selected", 64, 64, 3600, settingsValue()));
        budget.returnHome("budget");
        check(budget.returning() && budget.request(BASE).mining().finishing(), "Budget exhaustion requests a bounded final storage trip");
    }
    private static void storagePolicy() {
        for (var item : new net.minecraft.world.item.Item[] {Items.IRON_PICKAXE, Items.IRON_SWORD, Items.BREAD, Items.COOKED_BEEF, Items.BUCKET, Items.TORCH, Items.SHIELD})
            check(AIMiningStorage.supply(new ItemStack(item)), "Tools, food and essential supplies are retained: " + item);
        for (var item : new net.minecraft.world.item.Item[] {Items.RAW_IRON, Items.COAL, Items.DIAMOND, Items.COBBLESTONE, Items.DIRT})
            check(!AIMiningStorage.supply(new ItemStack(item)), "Ordinary ore and excavation cargo can be deposited: " + item);
    }
    private static void rejects(Runnable action, String message) { try { action.run(); throw new AssertionError(message); } catch (IllegalArgumentException expected) { check(true, message); } }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); checks++; }
}
