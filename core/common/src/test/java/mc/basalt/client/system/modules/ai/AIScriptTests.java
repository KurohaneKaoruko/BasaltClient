package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpRequest;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/** Production state-machine and controller entrypoints, without Minecraft worlds or external APIs. */
public final class AIScriptTests {
    private static int checks;
    private static final AIScriptTask.Target ORE = new AIScriptTask.Target(2, 64, 0, 0, "minecraft:iron_ore");
    private static final AIScriptTask.Target ITEM = new AIScriptTask.Target(2, 64, 0, 17, "invented-item-uuid");

    private AIScriptTests() { }

    public static void main(String[] args) throws Exception {
        checks += AIScriptCatalogTests.run();
        checks += AISurveyTests.run();
        limits();
        mining();
        chopping();
        collecting();
        smartRoutines();
        interruptions();
        noModel();
        isolation();
        surveyController();
        System.out.println("AI script checks passed: " + checks);
    }

    private static void limits() {
        for (String kind : List.of("mine_ores", "collect_items")) {
            int max = kind.equals("mine_ores") ? 64 : 4096;
            for (int radius = 0; radius <= 16; radius++) {
                try {
                    var config = new AIScriptTask.Config(kind, radius, max, 1800);
                    check(radius >= 4 && radius <= 12 && config.limit() == max, "Only bounded radii are accepted");
                } catch (IllegalArgumentException expected) { check(radius < 4 || radius > 12, "Out-of-range radii fail closed"); }
            }
            for (int[] values : new int[][] {{8, 0, 300}, {8, max + 1, 300}, {8, 1, 29}, {8, 1, 1801}}) {
                try { new AIScriptTask.Config(kind, values[0], values[1], values[2]); throw new AssertionError("Unbounded script accepted"); }
                catch (IllegalArgumentException expected) { check(true, "Reject invalid quantity/time"); }
            }
        }
        try { new AIScriptTask.Config("arbitrary_code", 8, 1, 30); throw new AssertionError("Unknown routine accepted"); }
        catch (IllegalArgumentException expected) { check(true, "No arbitrary scripts or command interpreter"); }
    }

    private static void mining() {
        for (boolean interrupted : new boolean[] {false, true}) {
            var script = new AIScriptTask(new AIScriptTask.Config("mine_ores", 8, 1, 300));
            check(!script.next(ready(ORE, "mine", 0)).terminal(), "Visible safe target receives one bounded action");
            if (interrupted) script.interrupted(); else script.actionFinished("mine");
            var waiting = script.next(sample(AIScriptTask.State.AIR, ORE, 0));
            check(waiting.action().type().equals("wait") && script.toJson().get("mined").getAsInt() == 0, "Wait for a fresh observation instead of trusting client prediction");
            script.actionFinished("wait");
            check(!script.next(sample(AIScriptTask.State.AIR, ORE, 0)).terminal() && script.toJson().get("mined").getAsInt() == 1,
                    "A confirmed disappearance is counted once, including a pause at the break tick");
            script.actionFinished("wait");
            var done = script.next(sample(AIScriptTask.State.EMPTY, null, 3));
            check(done.terminal() && done.successful() && script.toJson().get("mined").getAsInt() == 1, "Quantity bound finishes after checking drops, without any model decision");
        }
        var rejected = new AIScriptTask(new AIScriptTask.Config("mine_ores", 8, 1, 300));
        rejected.next(ready(ORE, "mine", 0)); rejected.actionFinished("mine");
        rejected.next(sample(AIScriptTask.State.AIR, ORE, 0)); rejected.actionFinished("wait");
        check(rejected.next(ready(ORE, "mine", 0)).terminal() && rejected.toJson().get("mined").getAsInt() == 0,
                "Server-restored blocks are not counted or mined repeatedly");
        var disappeared = new AIScriptTask(new AIScriptTask.Config("mine_ores", 8, 1, 300));
        disappeared.next(ready(ORE, "look", 0)); disappeared.actionFinished("look");
        disappeared.next(sample(AIScriptTask.State.AIR, ORE, 0));
        check(disappeared.toJson().get("mined").getAsInt() == 0, "An ore removed before the mine action is never counted");
    }

    private static void chopping() throws Exception {
        var config = new AIScriptTask.Config("chop_trees", 8, 1, 600);
        var log = new AIScriptTask.Target(2, 64, 0, 0, "minecraft:oak_log");
        check(config.chopping() && !config.mining() && config.allowsSpecial("script_chop")
                && !config.allowsSpecial("script_dig") && !config.allowsSpecial("script_harvest")
                && !new AIScriptTask.Config("mine_ores", 8, 1, 30).allowsSpecial("script_chop"), "Chopping cannot authorize mine or farm actions");
        var block = net.minecraft.world.level.block.Blocks.OAK_LOG.defaultBlockState();
        check(AITreeWorld.upright(block) && !AITreeWorld.upright(block.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS,
                net.minecraft.core.Direction.Axis.X)), "Horizontal log beams are excluded");
        var axe = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_AXE);
        axe.setDamageValue(axe.getMaxDamage() - 6);
        check(mc.basalt.client.utils.TreeHarvest.usableAxe(axe, 5), "An axe above the reserved durability can be used");
        axe.setDamageValue(axe.getMaxDamage() - 5);
        check(!mc.basalt.client.utils.TreeHarvest.usableAxe(axe, 5) && !mc.basalt.client.utils.TreeHarvest.usableAxe(
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE), 5), "Reject worn axes and pickaxes");
        var task = new AIScriptTask(config);
        task.next(ready(log, "look", 0)); task.interrupted();
        task.next(sample(AIScriptTask.State.AIR, log, 5));
        check(task.toJson().get("chopped").getAsInt() == 0 && task.toJson().get("collected").getAsInt() == 0,
                "A log lost while aiming and items gained while paused do not count");
        for (boolean restored : new boolean[] {true, false}) {
            task = new AIScriptTask(config);
            task.next(ready(log, "script_chop", 1)); task.actionFinished("script_chop");
            var delay = task.next(sample(AIScriptTask.State.AIR, log, 1));
            check(delay.action().type().equals("wait") && task.toJson().get("quantity").getAsInt() == 0, "Wait for server confirmation of a cut");
            task.actionFinished("wait");
            var verified = task.next(restored ? ready(log, "script_chop", 1) : sample(AIScriptTask.State.AIR, log, 4));
            if (restored) {
                check(verified.terminal() && !verified.successful() && task.toJson().get("chopped").getAsInt() == 0, "A restored log cannot trigger a retry");
            } else {
                check(!verified.terminal() && task.request(null).drops().equals(log.center()), "Check the area under the harvested trunk");
                task.actionFinished("wait");
                var done = task.next(sample(AIScriptTask.State.EMPTY, null, 4));
                check(done.successful() && task.toJson().get("quantity").getAsInt() == 1 && task.toJson().get("collected").getAsInt() == 3
                        && !task.toJson().has("mined"), "Count each selected log once even for modded multi-drop trees");
            }
        }
        try (var service = new AIControlService(null)) {
            check(service.submitScript("chop_trees", 12, 128, 3600).get("ok").getAsBoolean() && !service.allowsModelChat(), "Chop runs via the model-free controller");
            var current = (AIControlService.Task) field("task").get(service);
            service.requestEmergencyStop();
            check(current.isTerminal() && current.plannerFuture == null, "Emergency stop cancels logging without a model");
        }
    }

    private static void collecting() {
        for (int gain : new int[] {0, 1, 5}) {
            var script = new AIScriptTask(new AIScriptTask.Config("collect_items", 8, 4, 300));
            script.next(ready(ITEM, "collect", 20)); script.actionFinished("collect");
            check(script.next(sample(AIScriptTask.State.MISSING, ITEM, 20 + gain)).action().type().equals("wait"), "Allow inventory synchronization after a pickup action");
            script.actionFinished("wait"); script.next(sample(AIScriptTask.State.MISSING, ITEM, 20 + gain));
            script.actionFinished("wait"); var done = script.next(sample(AIScriptTask.State.EMPTY, null, 20 + gain));
            check(done.terminal() && script.toJson().get("collected").getAsInt() == gain, "Progress measures real inventory gains, not disappearing entities or stacks");
        }
        var denied = new AIScriptTask(new AIScriptTask.Config("collect_items", 8, 4, 300));
        denied.next(ready(ITEM, "collect", 0)); denied.actionFinished("collect");
        denied.next(ready(ITEM, "collect", 0)); denied.actionFinished("wait");
        check(denied.next(ready(ITEM, "collect", 0)).terminal(), "A still-present uncollected item cannot cause a retry loop");
    }

    private static void interruptions() {
        for (String action : List.of("look", "navigate", "select_hotbar")) {
            var script = new AIScriptTask(new AIScriptTask.Config("mine_ores", 8, 64, 300));
            for (int step = 0; step < 12; step++) {
                check(!script.next(ready(ORE, action, 0)).terminal(), "Finite per-target action budget");
                script.actionFinished(action);
            }
            check(script.next(ready(ORE, action, 0)).terminal(), "A stalled target is stopped at its fixed attempt bound");
        }
        var script = new AIScriptTask(new AIScriptTask.Config("mine_ores", 8, 64, 300));
        var empty = script.next(sample(AIScriptTask.State.EMPTY, null, 0));
        check(empty.terminal() && empty.successful() && empty.action() == null, "No visible target finishes locally without a model fallback");
        var blocked = script.next(AIScriptTask.Sample.blocked("danger"));
        check(blocked.terminal() && !blocked.successful() && blocked.action() == null, "Unsafe observations never execute actions");
    }

    private static void smartRoutines() {
        var guard = new AIScriptTask.Config("defend_area", 12, 1, 600);
        var enemy = new AIScriptTask.Target(3, 64, 0, 44, "enemy:one");
        var attack = new AIScriptTask.Sample(AIScriptTask.State.READY, enemy,
                AIScriptTask.action("attack", 0, 0, 0, 0, 0, 0, 44, 0, enemy.identity()), 0, "");
        for (var id : List.of("creeper", "warden", "wither", "ender_dragon", "player", "enderman", "piglin"))
            check(!AIDefendWorld.allowedType("minecraft:" + id), "No high-risk or neutral target " + id);
        check(AIDefendWorld.allowedType("minecraft:zombie") && !AIDefendWorld.allowedType("custom:zombie"), "Exact hostile allowlist");
        for (var evidence : List.of(AIScriptTask.State.MISSING, AIScriptTask.State.DEAD)) {
            var defend = new AIScriptTask(guard);
            check(defend.next(attack).action().type().equals("attack"), "Defense accepts an identified enemy");
            defend.actionFinished("attack");
            var result = defend.next(sample(evidence, enemy, 0));
            check(result.successful() == (evidence == AIScriptTask.State.DEAD), "Only confirmed death counts");
            check(defend.toJson().get("defeated").getAsInt() == (result.successful() ? 1 : 0), "Missing is not death");
        }
        var replaced = new AIScriptTask(guard);
        replaced.next(attack); replaced.actionFinished("attack");
        replaced.next(sample(AIScriptTask.State.DEAD, new AIScriptTask.Target(3, 64, 0, 44, "enemy:two"), 0));
        check(replaced.toJson().get("quantity").getAsInt() == 0, "Reused entity ids are not proof");
        var moving = new AIScriptTask(guard);
        for (int i = 0; i <= 64; i++) check(moving.next(ready(new AIScriptTask.Target(i % 5, 64, 0, 44, "enemy:one"), "look", 0)).terminal() == (i == 64), "Motion cannot reset attempt bounds");
        var crop = new AIScriptTask.Target(2, 64, 2, 0, "farm:minecraft:wheat_seeds");
        var harvest = farmAction("script_harvest", crop);
        var plant = farmAction("script_replant", crop);
        var farmConfig = new AIScriptTask.Config("farm_crops", 16, 1, 600);
        var sowConfig = new AIScriptTask.Config("plant_crops", 16, 1, 600);
        check(!sowConfig.allowsSpecial("script_harvest") && !farmConfig.allowsSpecial("script_dig")
                && !guard.allowsSpecial("script_replant"), "Special actions stay within the selected routine");
        check(new AIScriptTask(sowConfig).next(harvest).terminal(), "Sowing cannot harvest");
        check(new AIScriptTask(farmConfig).next(AIScriptTask.Sample.blocked("missing seed")).action() == null, "Missing seed stops before breaking");
        for (boolean pause : new boolean[] {false, true}) {
            var farm = new AIScriptTask(farmConfig);
            check(farm.next(harvest).action().type().equals("script_harvest"), "Harvest once");
            if (pause) farm.interrupted(); else farm.actionFinished("script_harvest");
            var air = sample(AIScriptTask.State.AIR, crop, 0);
            check(farm.next(air).action().ticks() == 10, "Wait beyond predicted break");
            farm.actionFinished("wait"); farm.next(air); farm.actionFinished("wait");
            check(farm.next(plant).action().type().equals("script_replant"), "Replant original plot");
            farm.actionFinished("script_replant");
            var seedling = sample(AIScriptTask.State.SEEDLING, crop, 0);
            farm.next(seedling); farm.actionFinished("wait");
            check(farm.toJson().get("quantity").getAsInt() == 0, "Predicted planting is not progress");
            var end = farm.next(pause ? air : seedling);
            check(end.terminal() && end.successful() != pause, "Rollback is never counted");
            check(farm.next(seedling) == end, "No replay after completion");
        }
        var sow = new AIScriptTask(sowConfig);
        sow.next(plant); sow.actionFinished("script_replant");
        check(sow.next(sample(AIScriptTask.State.SEEDLING, new AIScriptTask.Target(2, 64, 2, 0, "farm:minecraft:potato"), 0)).terminal()
                && sow.toJson().get("quantity").getAsInt() == 0, "Wrong plant is not credited");
        var watch = new AIScriptTask(new AIScriptTask.Config("watch_drops", 8, 3, 300));
        check(watch.next(sample(AIScriptTask.State.HOME, null, 2)).action().ticks() == 10, "Wait when empty");
        watch.interrupted(); watch.next(ready(ITEM, "collect", 20)); watch.actionFinished("collect");
        watch.next(sample(AIScriptTask.State.MISSING, ITEM, 23));
        check(watch.returning() && watch.toJson().get("quantity").getAsInt() == 3, "Return after actual gains, ignoring paused edits");
        var home = watch.request(new net.minecraft.world.phys.Vec3(0, 64, 0)).target();
        check(watch.next(ready(home, "navigate", 23)).action().type().equals("navigate"), "Return follows only the home route");
        check(watch.next(sample(AIScriptTask.State.HOME, home, 23)).successful(), "Finish at home");
    }
    private static AIScriptTask.Sample farmAction(String type, AIScriptTask.Target plot) {
        return new AIScriptTask.Sample(AIScriptTask.State.READY, plot, AIScriptTask.action(type, 1, 0, 0,
                plot.x(), plot.y(), plot.z(), 0, 0, "minecraft:wheat_seeds"), 0, "");
    }

    private static void noModel() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer endpoint = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        endpoint.createContext("/", exchange -> { requests.incrementAndGet(); exchange.sendResponseHeaders(500, -1); exchange.close(); });
        endpoint.start();
        try (var service = new AIControlService(null)) {
            check(service.submitScript("mine_ores", 8, 16, 300).get("ok").getAsBoolean(), "A script starts without a model or API key");
            var task = (AIControlService.Task) field("task").get(service);
            check(task.plannerFuture == null && !service.allowsModelChat(), "No planner is scheduled and model chat is disabled");
            service.requestPause(true); service.requestPause(false);
            check(task.state.equals("script_scanning") && task.plannerFuture == null && task.script != null, "Pause/resume never falls back to planning");
            check(service.sendMessage("do something", "auto", true).has("error") && service.submitTask("queued model goal", true).has("error"), "Natural language and model queues are rejected in script mode");
            check(service.continueTask("invented-memory", true).has("error") && service.executionMode("llm").has("error"), "Memory continuation and implicit mode switching cannot replace a running script");
            String url = "http://127.0.0.1:" + endpoint.getAddress().getPort() + "/v1";
            service.configure(url, "invented-model", "invented-key".toCharArray(), false, "", "BasaltScriptTest", "", "", "", "");
            check(task.state.equals("script_scanning") && task.plannerFuture == null, "Adding/switching a model does not restart a script");
            var plan = AIControlService.class.getDeclaredMethod("plan", AIControlService.Task.class, long.class); plan.setAccessible(true);
            plan.invoke(service, task, task.revision);
            try { service.decideChat(new JsonObject()); throw new AssertionError("Model chat accepted"); }
            catch (java.io.IOException expected) { check(true, "The actual chat entrypoint refuses script mode"); }
            var send = AIControlService.class.getDeclaredMethod("sendHttpRequest", HttpRequest.class); send.setAccessible(true);
            try { send.invoke(service, HttpRequest.newBuilder(URI.create(url)).GET().build()); throw new AssertionError("HTTP escaped script mode"); }
            catch (InvocationTargetException expected) { check(expected.getCause() instanceof InterruptedException, "Transport also blocks stale/late HTTP requests"); }
            check(requests.get() == 0, "Exactly zero HTTP requests, even with valid-looking model credentials");
            CompletableFuture<AIScriptTask.Sample> stale = new CompletableFuture<>(); field("scriptObservation").set(service, stale);
            service.requestPause(true);
            check(stale.isCancelled() && field("scriptObservation").get(service) == null, "Late asynchronous observations are discarded on pause");
            service.requestEmergencyStop();
            check(task.isTerminal() && !service.allowsModelChat(), "Stop preserves script-only mode");
            check(!service.executionMode("llm").has("error") && service.allowsModelChat(), "Only an explicit idle mode switch restores model access");
        } finally { endpoint.stop(0); }
    }

    private static void isolation() throws Exception {
        try (var first = new AIControlService(null); var second = new AIControlService(null)) {
            first.submitScript("collect_items", 4, 8, 30);
            check(!first.allowsModelChat() && second.allowsModelChat() && second.status().get("task").isJsonNull(), "Modes, tasks and cancellation stay in their own session");
            var task = (AIControlService.Task) field("task").get(first);
            check(!task.acceptsPlan(task.revision), "A script task cannot accept a model response");
            task.acceptPlan(List.of(AIScriptTask.action("mine", 160, 0, 0, 1, 64, 0, 0, 0)));
            check(task.actions.isEmpty(), "Late plans cannot inject actions into a script");
            task.startedAt = System.currentTimeMillis() - 31_000;
            var budget = AIControlService.class.getDeclaredMethod("checkScriptBudget", AIControlService.Task.class); budget.setAccessible(true);
            check(!(boolean) budget.invoke(first, task) && task.isTerminal(), "Wall-clock budget stops the actual controller");
        }
    }

    private static void surveyController() throws Exception {
        try (var service = new AIControlService(null); var other = new AIControlService(null)) {
            check(service.submitScript("survey_area", 8, 4, 30).get("ok").getAsBoolean(), "The new routine uses the actual script entrypoint without a model");
            var task = (AIControlService.Task) field("task").get(service);
            check(task.script.config.survey() && task.plannerFuture == null && !service.allowsModelChat(), "Survey does not schedule a model planner or enable model chat");
            task.startedAt = System.currentTimeMillis() - 31_000;
            var budget = AIControlService.class.getDeclaredMethod("checkScriptBudget", AIControlService.Task.class); budget.setAccessible(true);
            check(!(boolean) budget.invoke(service, task) && task.isTerminal(), "Survey obeys the controller wall-clock budget, including its return leg");
            check(other.allowsModelChat() && other.status().get("task").isJsonNull(), "Survey budget cancellation is isolated from other account services");
            check(service.submitScript("survey_area", 8, 2, 30).get("ok").getAsBoolean(), "A finished survey can be explicitly replaced with another local task");
            task = (AIControlService.Task) field("task").get(service);
            service.requestEmergencyStop();
            check(task.isTerminal() && task.plannerFuture == null, "Emergency stop cancels the new routine without a planner fallback");
        }
    }

    private static AIScriptTask.Sample ready(AIScriptTask.Target target, String action, int items) {
        return new AIScriptTask.Sample(AIScriptTask.State.READY, target, AIScriptTask.action(action, 1, 0, 0, target.x(), target.y(), target.z(), target.entityId(), 0), items, "");
    }
    private static AIScriptTask.Sample sample(AIScriptTask.State state, AIScriptTask.Target target, int items) { return new AIScriptTask.Sample(state, target, null, items, ""); }
    private static Field field(String name) throws Exception { Field field = AIControlService.class.getDeclaredField(name); field.setAccessible(true); return field; }
    private static void check(boolean pass, String message) { if (!pass) throw new AssertionError(message); checks++; }
}
