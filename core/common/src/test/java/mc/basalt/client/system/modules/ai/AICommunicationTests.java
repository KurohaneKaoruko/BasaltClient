package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/** Public chat uses its own schema and never expands the gameplay action protocol. */
public final class AICommunicationTests {
    private static int checks;

    public static void main(String[] args) throws Exception {
        UUID self = UUID.randomUUID(), human = UUID.randomUUID();
        check(!AICommunication.isListener(self, self, false), "The controlled character is not its own audience");
        check(!AICommunication.isListener(human, self, true), "Other automated characters are not human listeners");
        check(AICommunication.isListener(human, self, false), "An online human is a valid chat listener");
        check(!AICommunication.isListener(null, self, false), "A missing identity cannot make a server nonempty");
        check(AICommunication.parseDecision("{\"message\":\"你好！\",\"reason\":\"回应在线玩家的问候\"}").get("message").getAsString().equals("你好！"), "A short natural reply is accepted");
        check(AICommunication.parseDecision("{\"message\":\"\",\"reason\":\"这条通知不需要回复\"}").get("message").getAsString().isEmpty(), "The model can explicitly remain silent");
        for (String message : new String[]{"/op user", ".panic", "hello\n/kill", "hello\rworld", "§ahello", "a".repeat(257), "\u2028hello"}) {
            JsonObject decision = new JsonObject(); decision.addProperty("message", message); decision.addProperty("reason", "fixture");
            reject(decision.toString(), "Commands, multiline content and oversized output are rejected");
        }
        reject("{\"message\":\"hello\",\"reason\":\"ok\",\"actions\":[]}", "Chat cannot inject gameplay actions");
        reject("{\"message\":12,\"reason\":\"ok\"}", "Chat message must be a string");
        reject("{\"message\":\"hello\",\"reason\":\"\"}", "A public decision explanation is required");
        network();
        System.out.println("AI communication checks passed: " + checks);
    }

    private static void network() throws Exception {
        AtomicReference<JsonObject> request = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            request.set(JsonParser.parseString(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject());
            byte[] response = "{\"choices\":[{\"message\":{\"content\":\"{\\\"message\\\":\\\"你好\\\",\\\"reason\\\":\\\"回复在线真人\\\"}\"},\"finish_reason\":\"stop\"}]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json"); exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response); exchange.close();
        }); server.start();
        try (var service = new AIControlService(null)) {
            service.configure("http://127.0.0.1:" + server.getAddress().getPort() + "/v1", "fixture-model", "fixture-secret".toCharArray(), false,
                    "", "BasaltFixture", "Basalt", "", "", "");
            JsonObject context = new JsonObject(); JsonArray audience = new JsonArray(); audience.add("Human"); context.add("audience", audience);
            JsonObject decision = service.decideChat(context);
            check(decision.get("message").getAsString().equals("你好"), "Public-chat decisions use the actual model transport and strict parser");
            JsonObject schema = request.get().getAsJsonObject("response_format").getAsJsonObject("json_schema");
            check(schema.get("name").getAsString().equals("basalt_ai_chat") && schema.getAsJsonObject("schema").getAsJsonObject("properties").keySet().equals(Set.of("message", "reason")), "Chat requests have a separate schema without side effects");
            check(!request.get().toString().contains("fixture-secret"), "Credentials are absent from model prompt bodies");
            long revision = service.communicationRevision(); service.requestEmergencyStop();
            check(service.communicationRevision() > revision, "Emergency stop invalidates pending chat decisions");
            revision = service.communicationRevision(); service.requestPause(true);
            check(service.communicationRevision() > revision, "Pause invalidates pending chat decisions");
        } finally { server.stop(0); }
    }
    private static void reject(String json, String message) throws Exception { try { AICommunication.parseDecision(json); throw new AssertionError(message); } catch (IOException expected) { checks++; } }
    private static void check(boolean value, String message) { checks++; if (!value) throw new AssertionError(message); }
}
