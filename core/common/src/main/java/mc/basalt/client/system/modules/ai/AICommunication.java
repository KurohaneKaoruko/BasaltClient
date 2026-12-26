package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;

/** Private progress and explicitly enabled public chat have separate outputs and lifetimes. */
final class AICommunication implements AutoCloseable {
    private static final Set<AICommunication> ACTIVE = ConcurrentHashMap.newKeySet();
    private static final Set<String> TERMINAL = Set.of("completed", "completed_unverified", "cancelled", "failed", "rejected");
    private final Minecraft minecraft;
    private final AIControlService service;
    private final AIActor actor;
    private final BooleanSupplier reports, chatting;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(run -> {
        Thread thread = new Thread(run, "Basalt-AI-Chat"); thread.setDaemon(true); return thread;
    });
    private final Deque<JsonObject> received = new ArrayDeque<>();
    private final Deque<String> sent = new ArrayDeque<>();
    private final Object world;
    private final UUID owner;
    private Future<JsonObject> pending;
    private Future<Boolean> sending;
    private Set<UUID> audience = Set.of(), requestedAudience = Set.of();
    private volatile long generation;
    private long requestedGeneration, requestedRevision, nextRequest;
    private int ticks, lastReportTick = -200, lastSteps;
    private String taskId = "", taskState = "", lastSummary = "", lastSent = "";
    private boolean dirty;
    private volatile boolean allowed, closed;

    AICommunication(Minecraft minecraft, AIControlService service, AIActor actor,
                    BooleanSupplier reports, BooleanSupplier chatting) {
        this.minecraft = minecraft; this.service = service; this.actor = actor;
        this.reports = reports; this.chatting = chatting;
        world = minecraft == null ? null : minecraft.level;
        owner = minecraft == null || minecraft.player == null ? null : minecraft.player.getUUID();
        allowed = chatting.getAsBoolean(); ACTIVE.add(this);
    }

    static void receive(UUID sender, String message) {
        String text = clean(message, 512);
        if (text.isEmpty() || ACTIVE.stream().anyMatch(controller -> controller.sent.contains(text))) return;
        for (AICommunication controller : ACTIVE) controller.accept(sender, text);
    }

    private void accept(UUID sender, String text) {
        if (!validWorld() || !chatting.getAsBoolean() || !allowed || !service.allowsModelChat()) return;
        if (actor != null && actor.remoteAccount() && (actor.frame() == null || minecraft.level != actor.frame().level()
                || !minecraft.player.getUUID().equals(actor.frame().id()))) return;
        Map<UUID, String> listeners = listeners();
        if (listeners.isEmpty() || sender != null && !listeners.containsKey(sender)) return;
        JsonObject message = new JsonObject();
        message.addProperty("speaker", sender == null ? "server" : listeners.get(sender));
        message.addProperty("text", text); message.addProperty("time", System.currentTimeMillis());
        received.addLast(message);
        while (received.size() > 24) received.removeFirst();
        dirty = true;
    }

    void settingsChanged() {
        allowed = !closed && chatting.getAsBoolean(); generation++;
        cancelChat(); received.clear(); sent.clear(); audience = Set.of(); dirty = allowed;
    }

    void tick() {
        if (!validWorld()) { if (!closed) close(); return; }
        if (++ticks % 5 != 0) return;
        JsonObject status = service.status();
        report(status);
        if (allowed != chatting.getAsBoolean()) settingsChanged();
        if (!allowed || !service.allowsModelChat() || status.get("paused").getAsBoolean()) { cancelChat(); received.clear(); return; }
        Map<UUID, String> listeners = listeners();
        if (!audience.equals(listeners.keySet())) { audience = Set.copyOf(listeners.keySet()); dirty = true; }
        if (audience.isEmpty()) { cancelChat(); received.clear(); return; }
        if (sending != null && sending.isDone()) finishSend();
        if (pending != null && pending.isDone()) finishDecision(listeners);
        if (pending != null && requestedRevision != service.communicationRevision()) { cancelChat(); return; }
        if (!dirty || pending != null || sending != null || System.nanoTime() < nextRequest
                || !status.get("configured").getAsBoolean()) return;
        dirty = false; requestedGeneration = generation; requestedRevision = service.communicationRevision();
        requestedAudience = Set.copyOf(audience);
        JsonObject context = chatContext(status, listeners);
        nextRequest = System.nanoTime() + 15_000_000_000L;
        pending = executor.submit(() -> service.decideChat(context));
    }

    private void report(JsonObject status) {
        JsonObject task = status.has("task") && status.get("task").isJsonObject() ? status.getAsJsonObject("task") : null;
        if (task == null) return;
        String id = task.get("id").getAsString(), state = task.get("state").getAsString();
        int steps = task.get("steps").getAsInt();
        boolean fresh = !id.equals(taskId), changed = !state.equals(taskState);
        String summary = latestSummary(status, id);
        String message = "";
        if ((fresh || changed) && TERMINAL.contains(state)) message = switch (state) {
            case "completed", "completed_unverified" -> "本轮已结束：" + brief(summary.isBlank() ? task.get("message").getAsString() : summary, 110);
            case "cancelled" -> "已停止：" + brief(task.get("goal").getAsString(), 90);
            default -> "暂时无法继续：" + brief(task.get("message").getAsString(), 110);
        };
        else if (fresh) message = "开始处理：" + brief(task.get("goal").getAsString(), 90);
        else if (changed && state.equals("paused")) message = "已暂停：" + brief(task.get("goal").getAsString(), 90);
        else if (steps > lastSteps && ticks - lastReportTick >= 160 && !summary.isBlank() && !summary.equals(lastSummary)) message = brief(summary, 110);
        if (fresh || changed && (TERMINAL.contains(state) || state.equals("paused"))) dirty = true;
        taskId = id; taskState = state; lastSteps = steps;
        if (!message.isEmpty() && reports.getAsBoolean()) {
            minecraft.player.displayClientMessage(Component.literal(actor == null ? "[AI 操控] " : "[AI · " + actor.name() + "] ")
                    .withStyle(ChatFormatting.LIGHT_PURPLE).append(Component.literal(message).withStyle(ChatFormatting.GRAY)), false);
            lastReportTick = ticks; lastSummary = summary;
        }
    }

    private static String latestSummary(JsonObject status, String taskId) {
        JsonArray entries = status.getAsJsonArray("conversation");
        for (int i = entries.size() - 1; i >= 0; i--) {
            JsonObject entry = entries.get(i).getAsJsonObject();
            if (entry.get("taskId").getAsString().equals(taskId) && entry.get("kind").getAsString().equals("decision")) {
                String text = entry.get("text").getAsString(); int end = text.indexOf('\n');
                return end < 0 ? text : text.substring(0, end);
            }
        }
        return "";
    }

    private JsonObject chatContext(JsonObject status, Map<UUID, String> listeners) {
        JsonObject context = new JsonObject();
        context.addProperty("character", actor == null ? minecraft.player.getGameProfile().getName() : actor.name());
        JsonArray names = new JsonArray(); listeners.values().stream().limit(24).forEach(names::add); context.add("audience", names);
        JsonArray messages = new JsonArray(); received.forEach(entry -> messages.add(entry.deepCopy())); context.add("recent_chat", messages);
        context.add("observation", status.get("snapshot").deepCopy());
        context.addProperty("last_public_message", lastSent);
        context.addProperty("task_state", taskState);
        return context;
    }

    private void finishDecision(Map<UUID, String> listeners) {
        Future<JsonObject> finished = pending; pending = null;
        if (!maySend() || requestedAudience.stream().noneMatch(listeners::containsKey)) return;
        try {
            JsonObject decision = finished.get();
            String message = decision.get("message").getAsString();
            service.recordCommunication("chat_decision", (message.isEmpty() ? "保持安静：" : "准备聊天：") + decision.get("reason").getAsString());
            if (message.isEmpty() || sent.contains(message)) return;
            lastSent = message; sent.addLast(message); while (sent.size() > 12) sent.removeFirst();
            if (actor == null) {
                minecraft.getConnection().sendChat(message);
                service.recordCommunication("chat_sent", "已发送聊天：" + message);
            } else {
                long revision = requestedRevision, epoch = generation;
                Set<UUID> expected = requestedAudience;
                sending = actor.sendChat(message, expected, () -> allowed && !closed && service.allowsModelChat() && generation == epoch && service.communicationRevision() == revision);
            }
        } catch (Exception failure) {
            nextRequest = System.nanoTime() + 60_000_000_000L;
            service.recordCommunication("chat_error", "聊天决策未完成；本轮没有发送消息。");
        }
    }

    private void finishSend() {
        try { if (sending.get()) service.recordCommunication("chat_sent", "已发送聊天：" + lastSent); }
        catch (Exception failure) { service.recordCommunication("chat_error", "聊天未发送；角色或在线玩家状态已变化。"); }
        sending = null;
    }

    private boolean maySend() {
        return allowed && service.allowsModelChat() && chatting.getAsBoolean() && validWorld() && generation == requestedGeneration
                && service.communicationRevision() == requestedRevision;
    }

    private Map<UUID, String> listeners() {
        Map<UUID, String> result = new LinkedHashMap<>();
        if (actor != null && actor.remoteAccount()) {
            if (actor.frame() == null) return result;
            JsonArray online = JsonParser.parseString(actor.frame().json()).getAsJsonObject().getAsJsonArray("onlinePlayers");
            if (online != null) for (var value : online) {
                JsonObject player = value.getAsJsonObject(); UUID id = UUID.fromString(player.get("id").getAsString());
                if (isListener(id, actor.frame().id(), AIPlayerActor.isManaged(id))) result.put(id, player.get("name").getAsString());
            }
            return result;
        }
        if (minecraft.getConnection() == null) return result;
        UUID self = actor == null ? owner : actor.frame() == null ? null : actor.frame().id();
        for (var info : minecraft.getConnection().getOnlinePlayers()) {
            UUID id = info.getProfile().getId();
            if (isListener(id, self, AIPlayerActor.isManaged(id))) result.put(id, clean(info.getProfile().getName(), 40));
        }
        return result;
    }

    static boolean isListener(UUID id, UUID self, boolean managed) { return id != null && !id.equals(self) && !managed; }

    private boolean validWorld() {
        if (actor != null && actor.remoteAccount()) return !closed && actor.connected() && minecraft != null && minecraft.player != null;
        return !closed && minecraft != null && minecraft.level != null && minecraft.level == world && minecraft.player != null
                && minecraft.player.getUUID().equals(owner);
    }

    private void cancelChat() {
        if (pending != null) { pending.cancel(true); pending = null; }
        if (sending != null) { sending.cancel(false); sending = null; }
        generation++;
    }

    static JsonObject parseDecision(String content) throws IOException {
        try {
            JsonObject result = JsonParser.parseString(content).getAsJsonObject();
            if (!result.keySet().equals(Set.of("message", "reason"))) throw new IllegalArgumentException();
            String message = string(result, "message"), reason = string(result, "reason");
            if (message.length() > 256 || reason.isBlank() || reason.length() > 600 || !validMessage(message)) throw new IllegalArgumentException();
            result.addProperty("message", message.strip()); return result;
        } catch (RuntimeException invalid) { throw new IOException("Invalid chat decision"); }
    }

    private static String string(JsonObject value, String key) {
        var item = value.get(key);
        if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) throw new IllegalArgumentException();
        return item.getAsString();
    }

    static boolean validMessage(String message) {
        if (message == null || message.length() > 256) return false;
        String trimmed = message.strip();
        if (trimmed.startsWith("/") || trimmed.startsWith(".")) return false;
        return message.chars().noneMatch(value -> Character.isISOControl(value) || value == 0xA7 || value == 0x2028 || value == 0x2029);
    }

    static JsonObject chatSchema() {
        JsonObject properties = new JsonObject();
        for (String key : List.of("message", "reason")) { JsonObject type = new JsonObject(); type.addProperty("type", "string"); properties.add(key, type); }
        JsonObject schema = new JsonObject(); schema.addProperty("type", "object"); schema.add("properties", properties);
        JsonArray required = new JsonArray(); required.add("message"); required.add("reason"); schema.add("required", required); schema.addProperty("additionalProperties", false);
        JsonObject named = new JsonObject(); named.addProperty("name", "basalt_ai_chat"); named.addProperty("strict", true); named.add("schema", schema);
        JsonObject result = new JsonObject(); result.addProperty("type", "json_schema"); result.add("json_schema", named); return result;
    }

    private static String clean(String value, int limit) {
        if (value == null) return "";
        String text = value.replaceAll("§.", "").replaceAll("[\\p{Cntrl}\\u2028\\u2029]", " ").strip();
        return text.substring(0, Math.min(limit, text.length()));
    }

    private static String brief(String value, int limit) {
        String text = clean(value, limit + 1); return text.length() > limit ? text.substring(0, limit) + "…" : text;
    }

    @Override public void close() {
        if (closed) return;
        closed = true; allowed = false; cancelChat(); received.clear(); sent.clear(); ACTIVE.remove(this); executor.shutdownNow();
    }
}
