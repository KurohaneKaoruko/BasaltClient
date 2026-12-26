package mc.basalt.client.system.modules.ai;

import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import mc.basalt.client.system.settings.KeybindSetting;
import org.lwjgl.glfw.GLFW;

/** Pure action-language checks; no Minecraft world or network is required. */
public final class AIControlPolicyTests {
    private static int checks;

    private AIControlPolicyTests() {
    }

    public static void main(String[] args) throws Exception {
        acceptsSupportedActions();
        rejectsUnsafeTargets();
        autonomousTasks();
        publicDecisions();
        conversationBounds();
        planRevisions();
        researchSafety();
        responsesStreams();
        keyboardShortcuts();
        AIControlPathfinderTests.main(args);
        AIControlPlanningTests.main(args);
        AISessionMemoryTests.main(args);
        AISessionMemoryIntegrationTests.main(args);
        AIControlLifecycleTests.main(args);
        AIPlayerTests.main(args);
        AIWorkspaceTests.main(args);
        AICommunicationTests.main(args);
        AIPlayerSessionTests.main(args);
        System.out.println("AIControl policy checks passed: " + checks);
    }

    private static void acceptsSupportedActions() throws IOException {
        String fields = "\"forward\":0,\"strafe\":0,\"ticks\":0,\"yawDelta\":0,"
                + "\"pitchDelta\":0,\"targetX\":0,\"targetY\":0,\"targetZ\":0,"
                + "\"entityId\":0,\"sourceSlot\":0,\"targetSlot\":0,\"itemId\":\"\",\"recipeId\":\"\"";
        String json = "{\"actions\":["
                + "{\"type\":\"look\",\"forward\":0,\"strafe\":0,\"ticks\":0,\"yawDelta\":15,\"pitchDelta\":0,"
                + "\"targetX\":0,\"targetY\":0,\"targetZ\":0,\"entityId\":0,\"sourceSlot\":0,\"targetSlot\":0,\"itemId\":\"\",\"recipeId\":\"\"},"
                + "{\"type\":\"move\",\"forward\":1,\"strafe\":0,\"ticks\":2,\"yawDelta\":0,\"pitchDelta\":0,"
                + "\"targetX\":0,\"targetY\":0,\"targetZ\":0,\"entityId\":0,\"sourceSlot\":0,\"targetSlot\":0,\"itemId\":\"\",\"recipeId\":\"\"},"
                + "{\"type\":\"jump\",\"forward\":1,\"strafe\":0,\"ticks\":3,\"yawDelta\":0,\"pitchDelta\":0,"
                + "\"targetX\":0,\"targetY\":0,\"targetZ\":0,\"entityId\":0,\"sourceSlot\":0,\"targetSlot\":0,\"itemId\":\"\",\"recipeId\":\"\"},"
                + "{\"type\":\"mine\",\"forward\":0,\"strafe\":0,\"ticks\":20,\"yawDelta\":0,\"pitchDelta\":0,"
                + "\"targetX\":0,\"targetY\":0,\"targetZ\":0,\"entityId\":0,\"sourceSlot\":0,\"targetSlot\":0,\"itemId\":\"\",\"recipeId\":\"\"},"
                + "{\"type\":\"collect\",\"forward\":0,\"strafe\":0,\"ticks\":0,\"yawDelta\":0,\"pitchDelta\":0,"
                + "\"targetX\":0,\"targetY\":0,\"targetZ\":0,\"entityId\":7,\"sourceSlot\":0,\"targetSlot\":0,\"itemId\":\"\",\"recipeId\":\"\"},"
                + "{\"type\":\"inventory_move\",\"forward\":0,\"strafe\":0,\"ticks\":0,\"yawDelta\":0,\"pitchDelta\":0,"
                + "\"targetX\":0,\"targetY\":0,\"targetZ\":0,\"entityId\":0,\"sourceSlot\":9,\"targetSlot\":10,\"itemId\":\"\",\"recipeId\":\"\"},"
                + "{\"type\":\"select_hotbar\",\"forward\":0,\"strafe\":0,\"ticks\":0,\"yawDelta\":0,\"pitchDelta\":0,"
                + "\"targetX\":0,\"targetY\":0,\"targetZ\":0,\"entityId\":0,\"sourceSlot\":8,\"targetSlot\":0,\"itemId\":\"\",\"recipeId\":\"\"},"
                + "{\"type\":\"craft\",\"forward\":0,\"strafe\":0,\"ticks\":0,\"yawDelta\":0,\"pitchDelta\":0,"
                + "\"targetX\":0,\"targetY\":0,\"targetZ\":0,\"entityId\":0,\"sourceSlot\":0,\"targetSlot\":0,\"itemId\":\"\",\"recipeId\":\"minecraft:stick\"},"
                + "{\"type\":\"attack\",\"forward\":0,\"strafe\":0,\"ticks\":0,\"yawDelta\":0,\"pitchDelta\":0,"
                + "\"targetX\":0,\"targetY\":0,\"targetZ\":0,\"entityId\":7,\"sourceSlot\":0,\"targetSlot\":0,\"itemId\":\"\",\"recipeId\":\"\"},"
                + "{\"type\":\"eat\"," + fields + "}"
                + "]}";
        List<AIControlService.PlannedAction> actions = AIControlService.parsePlan(json);
        check(actions.size() == 10, "Supported action schema accepts a bounded local script");
        check("jump".equals(actions.get(2).type()) && actions.get(2).ticks() == 3,
                "Jump is a bounded, directional movement primitive");
        check("mine".equals(actions.get(3).type()) && actions.get(3).targetX() == 0,
                "Origin block coordinates remain valid mine targets");
        check(actions.get(3).toJson(3).get("ticks").getAsInt() == 20, "Mining duration is visible in the panel");
        check("select_hotbar".equals(actions.get(6).type()) && actions.get(6).toJson(6).get("sourceSlot").getAsInt() == 8,
                "Hotbar selection is constrained to the player hotbar");
        check("collect".equals(actions.get(4).type()) && actions.get(4).entityId() == 7,
                "Collection target is retained");
        String navigate = "{\"actions\":[{\"type\":\"navigate\",\"forward\":0,\"strafe\":0,\"ticks\":0,\"yawDelta\":0,\"pitchDelta\":0,"
                + "\"targetX\":12,\"targetY\":64,\"targetZ\":-3,\"entityId\":0,\"sourceSlot\":0,\"targetSlot\":0,\"itemId\":\"\",\"recipeId\":\"\"}]}";
        check("navigate".equals(AIControlService.parsePlan(navigate).getFirst().type())
                        && AIControlService.parsePlan(navigate).getFirst().toJson(0).get("targetX").getAsInt() == 12,
                "Navigation accepts only a bounded target coordinate payload");
        check("observe".equals(AIControlService.parsePlan("{\"actions\":[{\"type\":\"observe\","
                + fields + "}]} ").getFirst().type()), "Observation remains available as a standalone plan");
        String wait = "{\"actions\":[{\"type\":\"wait\",\"forward\":0,\"strafe\":0,\"ticks\":5,\"yawDelta\":0,\"pitchDelta\":0,"
                + "\"targetX\":0,\"targetY\":0,\"targetZ\":0,\"entityId\":0,\"sourceSlot\":0,\"targetSlot\":0,\"itemId\":\"\",\"recipeId\":\"\"}]}";
        check("wait".equals(AIControlService.parsePlan(wait).getFirst().type()), "Wait action is accepted in a separate plan");
        expectRejected("{\"actions\":["
                + "{\"type\":\"observe\"," + fields + "},"
                + "{\"type\":\"observe\"," + fields + "}]}" );
    }

    private static void rejectsUnsafeTargets() {
        expectRejected("{\"actions\":[{\"type\":\"attack\",\"forward\":0,\"strafe\":0,\"ticks\":0,\"yawDelta\":0,\"pitchDelta\":0,\"targetX\":0,\"targetY\":0,\"targetZ\":0,\"entityId\":0,\"sourceSlot\":0,\"targetSlot\":0,\"itemId\":\"\",\"recipeId\":\"\"}]}");
        expectRejected("{\"actions\":[{\"type\":\"inventory_move\",\"forward\":0,\"strafe\":0,\"ticks\":0,\"yawDelta\":0,\"pitchDelta\":0,\"targetX\":0,\"targetY\":0,\"targetZ\":0,\"entityId\":0,\"sourceSlot\":8,\"targetSlot\":10,\"itemId\":\"\",\"recipeId\":\"\"}]}");
        expectRejected("{\"actions\":[{\"type\":\"place\",\"forward\":0,\"strafe\":0,\"ticks\":0,\"yawDelta\":0,\"pitchDelta\":0,\"targetX\":1,\"targetY\":64,\"targetZ\":1,\"entityId\":0,\"sourceSlot\":0,\"targetSlot\":0,\"itemId\":\"not a resource id\",\"recipeId\":\"\"}]}");
        expectRejected("{\"actions\":[{\"type\":\"jump\",\"forward\":2,\"strafe\":0,\"ticks\":3,\"yawDelta\":0,\"pitchDelta\":0,\"targetX\":0,\"targetY\":0,\"targetZ\":0,\"entityId\":0,\"sourceSlot\":0,\"targetSlot\":0,\"itemId\":\"\",\"recipeId\":\"\"}]}");
        expectRejected("{\"actions\":[{\"type\":\"select_hotbar\",\"forward\":0,\"strafe\":0,\"ticks\":0,\"yawDelta\":0,\"pitchDelta\":0,\"targetX\":0,\"targetY\":0,\"targetZ\":0,\"entityId\":0,\"sourceSlot\":9,\"targetSlot\":0,\"itemId\":\"\",\"recipeId\":\"\"}]}");
    }

    private static void autonomousTasks() {
        var action = new AIControlService.PlannedAction("look", 0, 0, 0, 5, 0,
                0, 0, 0, 0, 0, 0, "", "");
        var automatic = new AIControlService.Task("automatic", "look around", 1000, true);
        automatic.plannedInSingleplayer = true;
        automatic.acceptPlan(List.of(action, action));
        check("awaiting_game".equals(automatic.state), "Autonomous tasks wait for a ready world without requiring confirmation");
        check(automatic.actions.size() == 2 && automatic.actionIndex == 0,
                "Autonomous responses retain a bounded local script and start at its first action");
        automatic.state = "running";
        automatic.actionIndex = 2;
        check(automatic.finishStep() && "replanning".equals(automatic.state), "An autonomous step starts fresh planning");
        automatic.acceptPlan(List.of(action));
        check("awaiting_game".equals(automatic.state) && !automatic.confirmationPending,
                "Subsequent autonomous steps never inherit a manual confirmation requirement");
        check(automatic.maxSteps() == 100,
                "Autonomous tasks retain an action-count limit without a fixed total time limit");
        automatic.steps = automatic.maxSteps() - 1;
        automatic.actionIndex = 1;
        check(!automatic.finishStep() && automatic.isTerminal(), "Autonomous execution stops at its task budget");
        var manual = new AIControlService.Task("manual", "look around", 1000, false);
        manual.plannedInSingleplayer = true;
        manual.acceptPlan(List.of(action));
        check("awaiting_confirmation".equals(manual.state), "Manual mode still requests confirmation");
        manual.state = "running";
        manual.confirmed = true;
        manual.finishStep();
        manual.acceptPlan(List.of(action));
        check("awaiting_confirmation".equals(manual.state) && !manual.confirmed,
                "Manual confirmation is cleared between steps");
        check(manual.maxSteps() == 10, "Manual tasks retain their action-count limit without a fixed total time limit");
        var multiplayer = new AIControlService.Task("multiplayer", "look around", 1000, true);
        multiplayer.acceptPlan(List.of(action));
        check("rejected".equals(multiplayer.state), "Autonomy does not enable side effects in multiplayer");
        var observe = new AIControlService.PlannedAction("observe", 0, 0, 0, 0, 0,
                0, 0, 0, 0, 0, 0, "", "");
        multiplayer.acceptPlan(List.of(observe));
        check("completed_unverified".equals(multiplayer.state), "An observe-only response ends the loop without claiming completion");
        check(automatic.toJson().get("autonomous").getAsBoolean()
                && automatic.toJson().get("maxSteps").getAsInt() == 100, "Status exposes execution mode and budget");
    }

    private static void publicDecisions() throws IOException {
        JsonObject response = new JsonObject();
        response.addProperty("summary", "已观察周围，现在保持原位。");
        response.addProperty("decision", "当前没有需要执行的动作。");
        response.add("message_intents", JsonParser.parseString("[\"guide\",\"new_task\"]").getAsJsonArray());
        response.add("research_queries", new com.google.gson.JsonArray());
        response.add("actions", JsonParser.parseString("[{\"type\":\"observe\",\"forward\":0,\"strafe\":0,\"ticks\":0,\"yawDelta\":0,\"pitchDelta\":0,\"targetX\":0,\"targetY\":0,\"targetZ\":0,\"entityId\":0,\"sourceSlot\":0,\"targetSlot\":0,\"itemId\":\"\",\"recipeId\":\"\"}]"));
        var decision = AIControlService.parseDecision(response.toString());
        check(decision.summary().equals(response.get("summary").getAsString())
                && decision.actions().size() == 1 && decision.messageIntents().equals(List.of("guide", "new_task")),
                "Public responses, message classification and allowlisted actions are retained together");
        response.add("research_queries", JsonParser.parseString("[\"how to obtain modded amber\"]").getAsJsonArray());
        decision = AIControlService.parseDecision(response.toString());
        check(decision.researchQueries().equals(List.of("how to obtain modded amber")),
                "Research requests are represented as a separate tool-planning turn");
        response.getAsJsonArray("actions").get(0).getAsJsonObject().addProperty("type", "look");
        response.getAsJsonArray("actions").get(0).getAsJsonObject().addProperty("yawDelta", 10);
        expectDecisionRejected(response.toString());
        response.getAsJsonArray("actions").get(0).getAsJsonObject().addProperty("type", "observe");
        response.getAsJsonArray("actions").get(0).getAsJsonObject().addProperty("yawDelta", 0);
        response.add("research_queries", JsonParser.parseString("[\"\"]").getAsJsonArray());
        expectDecisionRejected(response.toString());
        response.add("research_queries", JsonParser.parseString("[\"a\",\"b\",\"c\",\"d\"]").getAsJsonArray());
        expectDecisionRejected(response.toString());
        response.add("research_queries", new com.google.gson.JsonArray());
        response.addProperty("private_reasoning", "extra");
        expectDecisionRejected(response.toString());
        response.remove("private_reasoning");
        response.addProperty("summary", " ");
        expectDecisionRejected(response.toString());
        response.addProperty("summary", "a".repeat(2001));
        expectDecisionRejected(response.toString());
        response.addProperty("summary", 12);
        expectDecisionRejected(response.toString());
        response.addProperty("summary", "OK");
        response.getAsJsonArray("actions").get(0).getAsJsonObject().addProperty("type", "command");
        expectDecisionRejected(response.toString());
        response.getAsJsonArray("actions").get(0).getAsJsonObject().addProperty("type", "observe");
        response.add("message_intents", JsonParser.parseString("[\"maybe\"]").getAsJsonArray());
        expectDecisionRejected(response.toString());
        response.add("message_intents", JsonParser.parseString("[\"guide\"]").getAsJsonArray());
        response.add("actions", JsonParser.parseString("[]").getAsJsonArray());
        expectDecisionRejected(response.toString());
    }

    private static void conversationBounds() {
        var conversation = new AIControlConversation();
        JsonObject details = new JsonObject();
        details.addProperty("summary", "original");
        for (int index = 0; index < 205; index++) conversation.add("user", "message", "task", "消息" + index, details);
        details.addProperty("summary", "mutated");
        var snapshot = conversation.snapshot();
        check(snapshot.size() == 200 && snapshot.get(0).getAsJsonObject().get("id").getAsLong() == 6,
                "Conversation evicts the oldest events while keeping stable increasing IDs");
        snapshot.get(0).getAsJsonObject().addProperty("text", "changed externally");
        check(!conversation.snapshot().get(0).getAsJsonObject().get("text").getAsString().contains("externally")
                && conversation.snapshot().get(0).getAsJsonObject().getAsJsonObject("details").get("summary").getAsString().equals("original"),
                "Conversation snapshots and detail payloads are defensive copies");
        var modelContext = JsonParser.parseString(conversation.modelContext()).getAsJsonObject();
        var context = modelContext.getAsJsonArray("recentEvents");
        check(!context.isEmpty() && context.size() <= 200 && !context.get(0).getAsJsonObject().has("details")
                        && modelContext.has("memory") && modelContext.has("compactedSummary"),
                "Model context combines compact public events with protected memory and a bounded public summary");
        conversation.add("assistant", "decision", null, "a".repeat(5000), null);
        var recent = JsonParser.parseString(conversation.modelContext()).getAsJsonObject().getAsJsonArray("recentEvents");
        check(conversation.snapshot().get(199).getAsJsonObject().get("text").getAsString().length() == 4000
                && recent.get(recent.size() - 1).getAsJsonObject().get("text").getAsString().length() == 1500,
                "Both browser events and model context enforce text limits");
    }

    private static void planRevisions() {
        var task = new AIControlService.Task("versioned", "goal", 1000, true);
        task.revision = 4;
        check(task.acceptsPlan(4) && !task.acceptsPlan(3), "Only the current planning revision accepts a response");
        task.state = "paused";
        check(!task.acceptsPlan(4), "A paused task cannot accept a model response");
        task.state = "steering";
        check(!task.acceptsPlan(4), "A task awaiting input release cannot accept a response");
        task.state = "replanning";
        task.revision++;
        check(!task.acceptsPlan(4) && task.acceptsPlan(5), "Guidance and resume cannot reuse an old model response");
    }

    private static void researchSafety() {
        String query = AIControlService.sanitizeSearchQuery(
                "find amber recipe for player Steve on server=my-server world:Nether "
                        + "x=12,y=64,z=-3 password=hunter2 https://private.example/api?token=abc");
        check(query.contains("amber") && query.contains("recipe"),
                "Search sanitization preserves generic item and recipe terms");
        check(!query.contains("Steve") && !query.contains("my-server") && !query.contains("Nether")
                        && !query.contains("hunter2") && !query.contains("private.example")
                        && !query.contains("12") && !query.contains("64") && !query.contains("-3"),
                "Search sanitization removes player, server, world, credential, URL, and coordinate values");
        check(query.length() <= 160, "Search sanitization bounds the external query length");
        var task = new AIControlService.Task("research", "find an amber recipe", 1000, true);
        task.researchQueryCount = 12;
        task.researchContext = "bounded result";
        check(task.toJson().get("researchQueryCount").getAsInt() == 12,
                "Research usage remains visible as a bounded task status");
    }

    private static void responsesStreams() throws IOException {
        String response = "{\"status\":\"completed\",\"output\":[]}";
        String data = "{\"type\":\"response.completed\",\"response\":" + response + "}";
        String complete = "event: response.completed\ndata: " + data + "\n\n";
        check(readStream(complete).equals(JsonParser.parseString(response)), "Only the completed response object is returned");
        check(readStream("\uFEFF: comment\r\nid: ignored\r\nretry: 1000\r\n\r\n"
                + "event: response.completed\r\ndata: {\"type\":\"response.completed\",\r\n"
                + "data: \"response\":" + response + "}\r\n\r\n").equals(JsonParser.parseString(response)),
                "SSE accepts BOM, CRLF, comments, event fields, ignored metadata and multiple data lines");
        check(readStream("data: " + data + "\n\n").equals(JsonParser.parseString(response)),
                "The payload type identifies an event when the SSE event field is absent");
        check(readStream(complete.replace("\n", "\r")).equals(JsonParser.parseString(response)),
                "SSE also recognizes CR line endings");
        check(readStream("data: [DONE]\n\n" + complete).equals(JsonParser.parseString(response)),
                "DONE is ignored and cannot replace an explicit completed response");
        expectStreamRejected("", "response.completed");
        expectStreamRejected("data: [DONE]\n\n", "response.completed");
        expectStreamRejected("data: {\"type\":\"response.output_text.delta\",\"delta\":\"unsafe-model-text\"}\n\n", "response.completed");
        expectStreamRejected(complete.substring(0, complete.length() - 1), "response.completed");
        expectStreamRejected("data: {unquoted: 1}\n\n" + complete, "JSON");
        expectStreamRejected("data: []\n\n" + complete, "JSON");
        expectStreamRejected("data: {\"type\":3}\n\n" + complete, "type");
        expectStreamRejected("event: response.completed\ndata: {\"type\":\"response.failed\"}\n\n", "不一致");
        expectStreamRejected("data: {\"type\":\"response.output_text.delta\",\"delta\":[]}\n\n" + complete, "delta");
        expectStreamRejected("data: {\"type\":\"response.completed\",\"response\":[]}\n\n", "response 对象");
        expectStreamRejected("data: {\"type\":\"response.completed\"}\n\n", "response 对象");
        expectStreamRejected(complete.replace("\"status\":\"completed\"", "\"status\":true"), "response.status");
        expectStreamRejected(complete.replace("\"status\":\"completed\",", ""), "response.status");
        expectStreamRejected(complete.replace("\"status\":\"completed\"", "\"status\":\"incomplete\""), "response.status");
        expectStreamRejected(complete.replace("\"output\":[]", "\"output\":[],\"error\":{\"message\":\"unsafe-model-text\"}"), "服务错误");
        expectStreamRejected("event: response.failed\ndata: [DONE]\n\n" + complete, "JSON");
        for (String type : new String[]{"response.failed", "response.incomplete", "error", "response.refusal.done"}) {
            expectStreamRejected("event: " + type + "\ndata: {\"type\":\"" + type
                    + "\",\"message\":\"unsafe-model-text\"}\n\n" + complete,
                    type.equals("response.refusal.done") ? "拒绝" : type.equals("response.incomplete") ? "未完成" : "失败");
        }
        String padded = response.substring(0, response.length() - 1) + ",\"padding\":\"\"}";
        int padding = 32 * 1024 - padded.getBytes(StandardCharsets.UTF_8).length;
        String atLimit = padded.replace("\"padding\":\"\"", "\"padding\":\"" + "x".repeat(padding) + "\"");
        String boundedEvent = complete.replace(response, atLimit);
        check(readStream(boundedEvent).toString().getBytes(StandardCharsets.UTF_8).length == 32 * 1024,
                "The final response has an independent inclusive 32 KiB budget");
        expectStreamRejected(complete.replace(response, atLimit.replace("\"padding\":\"", "\"padding\":\"x")), "最终响应");
        expectStreamRejected(complete.replace(response, padded.replace("\"padding\":\"\"",
                "\"padding\":\"" + "界".repeat(12_000) + "\"")), "大小限制");
        expectStreamRejected(complete.replace("data: {", "data: " + " ".repeat(34 * 1024) + "{"), "完成事件");
        expectStreamRejected(":" + "x".repeat(AIControlResponsesStream.MAX_STREAM_BYTES) + "\n\n" + complete, "总大小");
        try {
            AIControlResponsesStream.read(new ByteArrayInputStream(new byte[]{(byte) 0xc3, 0x28, '\n'}), 32 * 1024);
            throw new AssertionError("Malformed UTF-8 was accepted");
        } catch (IOException expected) {
            check(expected.getMessage().contains("UTF-8"), "Malformed UTF-8 gets a fixed diagnostic");
        }
    }

    private static JsonObject readStream(String stream) throws IOException {
        return AIControlResponsesStream.read(new ByteArrayInputStream(stream.getBytes(StandardCharsets.UTF_8)), 32 * 1024);
    }

    private static void keyboardShortcuts() {
        int pause = GLFW.GLFW_KEY_F9;
        int stop = GLFW.GLFW_KEY_F10;
        check(AIControlInputPolicy.shortcut(pause, GLFW.GLFW_PRESS, pause, stop, false) == AIControlInputPolicy.Shortcut.PAUSE,
                "A custom pause binding dispatches on press");
        check(AIControlInputPolicy.shortcut(stop, GLFW.GLFW_PRESS, pause, stop, false) == AIControlInputPolicy.Shortcut.EMERGENCY_STOP,
                "A custom emergency binding dispatches on press");
        for (int oldKey : new int[]{GLFW.GLFW_KEY_F7, GLFW.GLFW_KEY_F8}) {
            check(AIControlInputPolicy.shortcut(oldKey, GLFW.GLFW_PRESS, pause, stop, false) == AIControlInputPolicy.Shortcut.NONE,
                    "Changing a binding leaves no hidden default shortcut: " + oldKey);
            check(AIControlInputPolicy.shortcut(oldKey, GLFW.GLFW_PRESS, KeybindSetting.NONE, KeybindSetting.NONE, false)
                            == AIControlInputPolicy.Shortcut.NONE,
                    "Clearing shortcuts leaves no default fallback: " + oldKey);
        }
        check(AIControlInputPolicy.shortcut(stop, GLFW.GLFW_PRESS, stop, stop, false) == AIControlInputPolicy.Shortcut.EMERGENCY_STOP,
                "Emergency stop takes priority when both shortcuts share a key");
        for (int key : new int[]{pause, stop, GLFW.GLFW_KEY_UNKNOWN, 0, -100, 270}) {
            check(AIControlInputPolicy.shortcut(key, GLFW.GLFW_PRESS, pause, stop, true) == AIControlInputPolicy.Shortcut.NONE,
                    "Capturing any settings binding bypasses AI shortcuts: " + key);
            for (int action : new int[]{GLFW.GLFW_RELEASE, GLFW.GLFW_REPEAT}) {
                check(AIControlInputPolicy.shortcut(key, action, pause, stop, false) == AIControlInputPolicy.Shortcut.NONE,
                        "Release and repeat cannot trigger shortcuts: " + key + "/" + action);
            }
        }
        for (int invalid : new int[]{GLFW.GLFW_KEY_UNKNOWN, 0, -100, 270}) {
            check(AIControlInputPolicy.shortcut(invalid, GLFW.GLFW_PRESS, invalid, invalid, false) == AIControlInputPolicy.Shortcut.NONE,
                    "UNKNOWN/NONE and invalid keyboard values never match even an equal stored value: " + invalid);
        }
        check(AIControlInputPolicy.allowPause(false, true, true), "Pause is available in a focused game without conflicts");
        check(!AIControlInputPolicy.allowPause(true, true, true) && !AIControlInputPolicy.allowPause(false, false, true)
                        && !AIControlInputPolicy.allowPause(false, true, false),
                "Screens, lost focus and module or vanilla key conflicts prevent pause");
        check(!AIControl.handleEmergencyStopKey(stop, GLFW.GLFW_PRESS), "A stopped module cannot handle emergency shortcuts");
        for (int action : new int[]{GLFW.GLFW_PRESS, GLFW.GLFW_REPEAT, GLFW.GLFW_RELEASE}) {
            check(!AIControlInputPolicy.suppressGameplayKey(true, true, action, true),
                    "Open screens keep presses, repeats and releases even when their keys also control the character");
            check(!AIControlInputPolicy.suppressGameplayKey(true, false, action, false),
                    "AI ownership preserves menu, client UI and other keys unrelated to character actions");
            check(!AIControlInputPolicy.suppressGameplayKey(false, false, action, true),
                    "Pausing AI hands gameplay keyboard input back to the user");
        }
        check(AIControlInputPolicy.suppressGameplayKey(true, false, GLFW.GLFW_PRESS, true)
                        && AIControlInputPolicy.suppressGameplayKey(true, false, GLFW.GLFW_REPEAT, true),
                "Character action presses and repeats are still blocked while AI owns gameplay input");
        check(!AIControlInputPolicy.suppressGameplayKey(true, false, GLFW.GLFW_RELEASE, true),
                "Key release always reaches vanilla so a key held before AI takeover cannot remain stuck");
    }

    private static void expectStreamRejected(String stream, String diagnostic) {
        try {
            readStream(stream);
            throw new AssertionError("Invalid or incomplete Responses stream was accepted");
        } catch (IOException expected) {
            check(expected.getMessage().contains(diagnostic) && !expected.getMessage().contains("unsafe-model-text"),
                    "Invalid streams fail with a fixed, safe diagnostic: " + diagnostic);
        }
    }

    private static void expectDecisionRejected(String json) {
        try {
            AIControlService.parseDecision(json);
            throw new AssertionError("Invalid public decision was accepted");
        } catch (IOException expected) { checks++; }
    }

    private static void expectRejected(String json) {
        try {
            AIControlService.parsePlan(json);
            throw new AssertionError("Unsafe action was accepted");
        } catch (IOException expected) {
            checks++;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
