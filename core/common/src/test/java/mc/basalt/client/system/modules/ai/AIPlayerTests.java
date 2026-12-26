package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/** Player identity isolation and shared-model/multiple-controller regression coverage. */
public final class AIPlayerTests {
    private static int checks;

    public static void main(String[] args) throws Exception {
        identities();
        failedJoin();
        sharedModels();
        accountPlans();
        System.out.println("AI player checks passed: " + checks);
    }

    private static void identities() {
        UUID owner = UUID.randomUUID();
        UUID id = AIPlayerActor.identity(owner, "BasaltAI");
        check(id.equals(AIPlayerActor.identity(owner, "BasaltAI")), "A returning AI player has the same saved identity");
        check(!id.equals(owner), "An AI player never uses its owner's playerdata identity");
        check(!id.equals(UUID.nameUUIDFromBytes("OfflinePlayer:BasaltAI".getBytes(StandardCharsets.UTF_8))),
                "An AI player does not overwrite a same-named offline account");
        check(!id.equals(AIPlayerActor.identity(UUID.randomUUID(), "BasaltAI")), "Different owners have distinct AI inventories");
        check(!id.equals(AIPlayerActor.identity(owner, "OtherAI")), "Different AI names have separate playerdata");
        check(AIPlayerActor.validName("Basalt_AI1"), "A normal Minecraft player name is accepted");
        for (String invalid : new String[] {"", "has spaces", "../player", "a:b", "a\\b", "玩家", "a".repeat(17)}) {
            check(!AIPlayerActor.validName(invalid), "Invalid player name is rejected");
        }
    }

    private static void failedJoin() {
        AIPlayerSession session = new AIPlayerSession(UUID.randomUUID().toString(), "FailedAI", null, 16);
        var models = new AIControlService.ModelState();
        try {
            AccountActor actor = new AccountActor();
            session.actor = actor;
            session.service = new AIControlService(null, models, actor, session.conversation);
            session.joining = java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("spawn failed"));
            session.tick();
            session.tick();
            check(session.service == null && session.actor == null && session.joining == null && actor.closed,
                    "Failed join releases the pending actor and controller so the session can be retried");
            check(session.message.contains("spawn failed"), "No tick replaces the original join failure with an idle status");
        } finally { session.close(); models.destroy(); }
    }

    private static void sharedModels() throws Exception {
        var models = new AIControlService.ModelState();
        try (var human = new AIControlService(null, models); var bot = new AIControlService(null, models)) {
            JsonObject configured = human.configure("http://127.0.0.1:1/v1", "fixture-model", "fixture-key".toCharArray(),
                    false, "", "BasaltFixture/1", "Basalt", "", "", "");
            check(configured.get("configured").getAsBoolean() && bot.status().get("configured").getAsBoolean(),
                    "A second controller reuses the configured model without another key entry");
            human.requestPause(true);
            check(!bot.status().get("paused").getAsBoolean(), "Pausing one controller does not pause the other");
            snapshot(human, 10, "minecraft:diamond");
            snapshot(bot, -20, "minecraft:emerald");
            check(human.gameState().getAsJsonObject("snapshot").get("x").getAsInt() == 10
                    && bot.gameState().getAsJsonObject("snapshot").get("x").getAsInt() == -20,
                    "Controllers share model settings while retaining their own world observations");
            human.updateGameAccessScope("limited", List.of("player"));
            check(!bot.status().getAsJsonObject("snapshot").has("inventory"),
                    "Shared scope restrictions apply immediately to the other panel's snapshot");
            bot.close();
            check(human.status().get("configured").getAsBoolean(), "Closing one controller preserves the other's shared model key");
            String id = human.status().get("activeModelId").getAsString();
            human.removeModel(id);
            check(!bot.status().get("configured").getAsBoolean(), "Removed shared models are no longer reported as configured");
        } finally { models.destroy(); }
    }

    private static void snapshot(AIControlService service, int x, String item) throws Exception {
        JsonObject snapshot = new JsonObject();
        snapshot.addProperty("available", true);
        snapshot.addProperty("x", x);
        var items = new com.google.gson.JsonArray();
        JsonObject stack = new JsonObject(); stack.addProperty("item", item); items.add(stack);
        snapshot.add("inventory", items);
        var field = AIControlService.class.getDeclaredField("fullSnapshotJson");
        field.setAccessible(true); field.set(service, snapshot.toString());
    }

    private static void accountPlans() throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            exchange.getRequestBody().readAllBytes();
            String plan = "{\"summary\":\"前进一步\",\"decision\":\"当前账号地面安全\",\"message_intents\":[],\"research_queries\":[],\"actions\":[{\"type\":\"move\",\"forward\":1,\"strafe\":0,\"ticks\":4,\"yawDelta\":0,\"pitchDelta\":0,\"targetX\":0,\"targetY\":0,\"targetZ\":0,\"entityId\":0,\"sourceSlot\":0,\"targetSlot\":0,\"itemId\":\"\",\"recipeId\":\"\"}]}";
            JsonObject message = new JsonObject(); message.addProperty("content", plan);
            JsonObject choice = new JsonObject(); choice.add("message", message);
            var choices = new com.google.gson.JsonArray(); choices.add(choice);
            JsonObject body = new JsonObject(); body.add("choices", choices);
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json"); exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes); exchange.close();
        }); server.start();
        var models = new AIControlService.ModelState();
        AccountActor actor = new AccountActor();
        try (var local = new AIControlService(null, models); var account = new AIControlService(null, models, actor)) {
            local.configure("http://127.0.0.1:" + server.getAddress().getPort() + "/v1", "fixture", "fixture-key".toCharArray(), false, "", "BasaltFixture", "", "", "", "");
            account.status(); account.submitTask("move the selected background account", true); awaitPlan(account);
            check(account.status().getAsJsonObject("task").get("state").getAsString().equals("awaiting_game"), "A bound background account can accept an independently validated action in multiplayer");
            account.tick();
            check(actor.executed == 1, "A background account plan reaches only its own actor");
            check(!account.isTakingInput(), "A background task never detaches the on-screen account's mouse");
            actor.foreground = true;
            check(account.isTakingInput(), "An explicitly started task follows its account to the foreground");
            actor.screenOpen = true;
            check(!account.isTakingInput(), "A manually opened screen releases foreground input");
            account.tick();
            check(actor.executed == 1 && !account.status().getAsJsonObject("task").get("state").getAsString().equals("cancelled"),
                    "Screen waiting neither executes another action nor cancels the account task");
            account.requestPause(true);
            check(!account.isTakingInput() && actor.paused, "Foreground pause releases input and pauses the same actor");
            actor.screenOpen = false; account.requestPause(false);
            check(account.isTakingInput() && !actor.paused, "Explicit resume restores only the selected account's task");
            account.requestEmergencyStop();
            check(!account.isTakingInput(), "Emergency stop relinquishes foreground input while keeping the account connected");
            local.submitTask("move the local character", true); awaitPlan(local);
            check(local.status().getAsJsonObject("task").get("state").getAsString().equals("rejected"), "Account permission does not enable side effects for an unbound local controller");
        } finally { models.destroy(); server.stop(0); }
    }

    private static void awaitPlan(AIControlService service) throws Exception {
        var taskField = AIControlService.class.getDeclaredField("task"); taskField.setAccessible(true);
        Object task = taskField.get(service); var futureField = task.getClass().getDeclaredField("plannerFuture"); futureField.setAccessible(true);
        ((java.util.concurrent.Future<?>) futureField.get(task)).get(10, java.util.concurrent.TimeUnit.SECONDS);
    }

    private static final class AccountActor implements AIActor {
        final UUID id = UUID.randomUUID(); int executed; boolean foreground, screenOpen, paused, closed;
        @Override public Frame frame() { return new Frame(null, id, new net.minecraft.world.phys.Vec3(0, 64, 0), "{\"available\":true,\"x\":0,\"y\":64,\"z\":0,\"gameMode\":\"survival\",\"onGround\":true}", true); }
        @Override public String name() { return "FixtureAccount"; }
        @Override public double radius() { return 32; }
        @Override public String message() { return "fixture"; }
        @Override public boolean remoteAccount() { return true; }
        @Override public boolean controlsForeground() { return foreground; }
        @Override public boolean waitingForScreen() { return foreground && screenOpen; }
        @Override public java.util.concurrent.CompletableFuture<String> execute(AIControlService.PlannedAction action, net.minecraft.world.phys.Vec3 origin, int budget) { executed++; return java.util.concurrent.CompletableFuture.completedFuture(""); }
        @Override public java.util.concurrent.CompletableFuture<Boolean> sendChat(String message, java.util.Set<UUID> audience, java.util.function.BooleanSupplier allowed) { return java.util.concurrent.CompletableFuture.completedFuture(false); }
        @Override public void pause(boolean paused) { this.paused = paused; }
        @Override public void stopActions() { }
        @Override public void close() { closed = true; }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
