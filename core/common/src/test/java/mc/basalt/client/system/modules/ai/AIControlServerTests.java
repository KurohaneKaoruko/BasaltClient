package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/** Real loopback HTTP checks; no game window, model request, or real credential is used. */
public final class AIControlServerTests {
    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private static int checks;

    private AIControlServerTests() {}

    public static void main(String[] args) throws Exception {
        try (var service = new AIControlService(null); var server = new AIControlServer(service, 0)) {
            server.start();
            URI uri = server.listeningUri();
            HttpResponse<String> index = get(uri, "", null, null);
            check(index.statusCode() == 200, "Panel document loads");
            String token = capture(index.body(), "name=\"basalt-token\" content=\"([^\"]+)\"");
            String nonce = capture(index.body(), "nonce=\"([^\"]+)\"");
            check(!token.isBlank() && !nonce.isBlank() && !index.body().contains("__TOKEN__"), "Session placeholders are replaced");
            String csp = index.headers().firstValue("Content-Security-Policy").orElse("");
            check(csp.contains("script-src 'nonce-" + nonce + "'") && !csp.contains("unsafe-inline"), "Only the page's nonce can authorize scripts");
            check(csp.contains("style-src 'self'") && csp.contains("frame-ancestors 'none'"), "Styles are local and panel framing is blocked");
            check("no-store".equals(index.headers().firstValue("Cache-Control").orElse("")), "Credential-bearing page is not cached");
            check(index.body().contains("value=\"chat_completions\"")
                            && index.body().contains("value=\"responses\"")
                            && index.body().contains("value=\"anthropic_messages\"")
                            && !index.body().contains("value=\"auto\""),
                    "The protocol selector exposes only explicit OpenAI and Anthropic protocols");
            check(!capture(get(uri, "", null, null).body(), "nonce=\"([^\"]+)\"").equals(nonce), "Each document gets a fresh nonce");
            assets(uri, token);
            accessControls(uri, token);
            gameApiAccess(uri, token, service);
            configuration(uri, token);
            modelLibrary(uri, token);
            modelConnectionTest(uri, token, service);
            executionModes(uri, token);
        }
        messagesAndPause();
        scripts();
        responseBodyLifetime();
        planningCancellation();
        System.out.println("AIControl HTTP checks passed: " + checks);
    }

    private static void scripts() throws Exception {
        try (var service = new AIControlService(null); var server = new AIControlServer(service, 0)) {
            server.start(); URI uri = server.listeningUri();
            String token = capture(get(uri, "", null, null).body(), "name=\"basalt-token\" content=\"([^\"]+)\"");
            String body = "{\"kind\":\"mine_ores\",\"radius\":8,\"limit\":16,\"seconds\":300}";
            check(get(uri, "api/mining-ores", null, origin(uri)).statusCode() == 403, "Ore registry requires panel authorization");
            check(get(uri, "api/scripts/catalog", null, origin(uri)).statusCode() == 403, "Script directory requires panel authorization");
            JsonObject directory = JsonParser.parseString(get(uri, "api/scripts/catalog", token, origin(uri)).body()).getAsJsonObject();
            check(directory.getAsJsonArray("scripts").size() == AIScriptCatalog.all().size(), "Web and native script directories share one extensible catalog");
            var catalogResponse = get(uri, "api/mining-ores", token, origin(uri));
            JsonObject catalog = JsonParser.parseString(catalogResponse.body()).getAsJsonObject();
            check(catalogResponse.statusCode() == 200 && catalog.getAsJsonArray("ores").size() > 0, "Authenticated panel can discover actual installed ore IDs");
            String expedition = "{\"kind\":\"mine_selected\",\"radius\":64,\"limit\":256,\"seconds\":3600,\"mining\":" + new AIMiningSettings(java.util.Set.of("minecraft:iron_ore"), "minecraft:overworld", 0, 80, 0, 8, 0, 100).toJson() + "}";
            check(post(uri, "api/scripts", token, origin(uri), null, "application/json", expedition).statusCode() == 403, "Excavation/storage permission cannot bypass CSRF");
            JsonObject rejected = JsonParser.parseString(post(uri, "api/scripts", token, origin(uri), token, "application/json", expedition).body()).getAsJsonObject();
            check(!rejected.get("ok").getAsBoolean(), "Foreground endpoint rejects AI-only excavation and storage");
            check(post(uri, "api/scripts", token, origin(uri), null, "application/json", body).statusCode() == 403, "Scripts require CSRF authorization");
            check(post(uri, "api/scripts", token, "https://example.invalid", token, "application/json", body).statusCode() == 403, "Scripts reject foreign origins");
            for (String invalid : new String[] {"{}", body.replace("\"radius\":8", "\"radius\":8.5"), body.replace("\"limit\":16", "\"limit\":\"16\""), body.replace("\"seconds\":300", "\"seconds\":null"), body.replace("}", ",\"code\":\"ignored\"}")}) {
                check(post(uri, "api/scripts", token, origin(uri), token, "application/json", invalid).statusCode() == 400, "Strict script shape/integer validation");
            }
            JsonObject accepted = JsonParser.parseString(post(uri, "api/scripts", token, origin(uri), token, "application/json", body).body()).getAsJsonObject();
            check(accepted.get("ok").getAsBoolean() && accepted.getAsJsonObject("data").get("executionMode").getAsString().equals("script"), "Local scripts need neither model configuration nor transmission consent");
            check(!service.allowsModelChat(), "The authenticated script endpoint disables model chat");
            service.requestEmergencyStop();
            check(post(uri, "api/execution-mode", token, origin(uri), null, "application/json", "{\"mode\":\"llm\"}").statusCode() == 403, "Returning to LLM mode also requires CSRF protection");
            check(post(uri, "api/execution-mode", token, origin(uri), token, "application/json", "{\"mode\":\"llm\"}").statusCode() == 200 && service.allowsModelChat(), "An explicit authorized mode switch restores the LLM entrypoint");
        }
    }

    private static void messagesAndPause() throws Exception {
        try (var service = new AIControlService(null); var server = new AIControlServer(service, 0)) {
            server.start();
            URI uri = server.listeningUri();
            String token = capture(get(uri, "", null, null).body(), "name=\"basalt-token\" content=\"([^\"]+)\"");
            check(post(uri, "api/messages", token, origin(uri), null, "application/json", "{}").statusCode() == 403,
                    "Messages require CSRF protection");
            check(post(uri, "api/pause", token, null, token, "application/json", "{\"paused\":true}").statusCode() == 403,
                    "Pause requires a same-origin request");
            for (String invalid : new String[]{"{}", "{\"paused\":\"true\"}", "{\"paused\":null}"}) {
                check(post(uri, "api/pause", token, origin(uri), token, "application/json", invalid).statusCode() == 400,
                        "Pause rejects non-boolean state");
            }
            check(post(uri, "api/pause", token, origin(uri), token, "application/json", "{\"paused\":true}").statusCode() == 200,
                    "Pausing without an active task succeeds");
            check(service.status().get("paused").getAsBoolean(), "Status exposes the global pause state");
            for (String invalid : new String[]{
                    "{\"message\":\"hello\",\"autonomous\":true}",
                    "{\"message\":\"hello\",\"intent\":\"unknown\",\"autonomous\":true,\"consent\":true}",
                    "{\"message\":\"hello\",\"intent\":\"auto\",\"autonomous\":\"true\",\"consent\":true}",
                    "{\"message\":\" \",\"autonomous\":true,\"consent\":true}"}) {
                check(post(uri, "api/messages", token, origin(uri), token, "application/json", invalid).statusCode() == 400,
                        "Messages validate consent, intent, execution mode and text");
            }
            JsonObject created = sendMessage(uri, token, "first goal", null, true);
            String id = created.get("id").getAsString();
            check(created.get("state").getAsString().equals("paused") && created.get("autonomous").getAsBoolean(),
                    "A first ordinary message creates an autonomous task without requiring an intent selector");
            JsonObject guided = sendMessage(uri, token, "stay near the starting point", "auto", false);
            check(id.equals(guided.get("id").getAsString()) && guided.get("autonomous").getAsBoolean(),
                    "A follow-up is sent as plain text without selecting its intent");
            JsonObject queued = sendMessage(uri, token, "second goal", "task", false);
            check(queued.get("state").getAsString().equals("queued"), "New tasks can be queued during a paused conversation");
            JsonObject replaced = sendMessage(uri, token, "replacement goal", "auto", false);
            JsonObject status = service.status();
            check(replaced.get("id").getAsString().equals(id) && replaced.get("state").getAsString().equals("paused"),
                    "New messages stay with the active task until the model classifies them");
            check(status.getAsJsonArray("queue").size() == 1 && status.getAsJsonArray("history").isEmpty(),
                    "Explicitly queued tasks remain queued without replacing the active task");
            check(status.getAsJsonArray("conversation").asList().stream().anyMatch(event -> event.getAsJsonObject()
                    .get("kind").getAsString().equals("message")), "Status exposes ordinary user messages in the conversation");
            int count = status.getAsJsonArray("conversation").size();
            service.requestPause(true);
            check(service.status().getAsJsonArray("conversation").size() == count, "Repeated pause requests are idempotent");
            check(post(uri, "api/pause", token, origin(uri), token, "application/json", "{\"paused\":false}").statusCode() == 200
                    && !service.isPaused(), "Resume is available through the same pause API");
            service.requestEmergencyStop();
            check(service.status().getAsJsonArray("queue").isEmpty(), "Emergency stop clears queued conversation tasks");
        }
    }

    private static JsonObject sendMessage(URI uri, String token, String text, String intent, boolean autonomous) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("message", text);
        if (intent != null) body.addProperty("intent", intent);
        body.addProperty("autonomous", autonomous);
        body.addProperty("consent", true);
        HttpResponse<String> response = post(uri, "api/messages", token, origin(uri), token, "application/json", body.toString());
        if (response.statusCode() != 202) throw new AssertionError("Expected an accepted conversation message");
        return JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonObject("data");
    }

    private static void assets(URI uri, String token) throws Exception {
        for (String path : new String[]{"styles.css", "app.js", "favicon.svg"}) {
            HttpResponse<String> asset = get(uri, path, null, null);
            check(asset.statusCode() == 200 && !asset.body().isBlank(), "Allowlisted asset loads: " + path);
            check(!asset.body().contains(token), "Public assets never contain the session token");
            check("nosniff".equals(asset.headers().firstValue("X-Content-Type-Options").orElse("")), "Assets disable MIME sniffing");
        }
        check(get(uri, "styles.css", null, "https://example.invalid").statusCode() == 403, "Foreign origins cannot load UI assets");
        check(get(uri, "../config.json", token, null).statusCode() == 404, "Unknown files are never served");
        check(get(uri, "assets/basalt-client/ai/index.html", token, null).statusCode() == 404, "Resource paths are not a directory server");
    }

    private static void accessControls(URI uri, String token) throws Exception {
        check(get(uri, "api/status", null, null).statusCode() == 403, "Status requires authorization");
        check(get(uri, "api/status", token, "https://example.invalid").statusCode() == 403, "Status rejects foreign origins");
        check(get(uri, "api/status", token, null).statusCode() == 200, "Status accepts the session token");
        check(post(uri, "api/stop", token, null, token, "application/json", "{}").statusCode() == 403, "Mutations require an Origin");
        check(post(uri, "api/stop", token, origin(uri), null, "application/json", "{}").statusCode() == 403, "Mutations require CSRF protection");
        check(post(uri, "api/stop", token, origin(uri), token, "text/plain", "{}").statusCode() == 403, "Mutations require JSON");
    }

    private static void gameApiAccess(URI uri, String panelToken, AIControlService service) throws Exception {
        check(post(uri, "api/game/token", panelToken, null, panelToken, "application/json", "{}").statusCode() == 403,
                "Game token delivery requires a browser same-origin request");
        check(post(uri, "api/game/token", panelToken, origin(uri), null, "application/json", "{}").statusCode() == 403,
                "Game token delivery requires panel CSRF protection");
        check(post(uri, "api/game/token", panelToken, "https://example.invalid", panelToken,
                        "application/json", "{}").statusCode() == 403,
                "Cross-origin callers cannot retrieve the game token");

        HttpResponse<String> delivery = post(uri, "api/game/token", panelToken, origin(uri), panelToken,
                "application/json", "{}");
        JsonObject delivered = JsonParser.parseString(delivery.body()).getAsJsonObject();
        String gameToken = delivered.get("token").getAsString();
        check(delivery.statusCode() == 200 && delivered.get("ok").getAsBoolean() && !gameToken.isBlank()
                        && "no-store".equals(delivery.headers().firstValue("Cache-Control").orElse("")),
                "Explicit same-origin panel action delivers the independent game token without caching");

        check(get(uri, "api/game/capabilities", panelToken, null).statusCode() == 403,
                "Panel bearer cannot call game routes");
        HttpResponse<String> capabilities = get(uri, "api/game/capabilities", gameToken, null);
        JsonObject capabilityJson = JsonParser.parseString(capabilities.body()).getAsJsonObject();
        check(capabilities.statusCode() == 200 && capabilityJson.get("authorization").getAsString()
                        .equals("Bearer <game API token>") && !capabilities.body().contains(gameToken),
                "Native loopback bearer reads capabilities without the token being echoed");
        HttpResponse<String> foreign = get(uri, "api/game/capabilities", gameToken, "https://example.invalid");
        check(foreign.statusCode() == 403 && foreign.headers().firstValue("Access-Control-Allow-Origin").isEmpty(),
                "Foreign Origins are denied and no CORS permission is emitted");

        for (String path : new String[]{"api/status", "api/config", "api/tasks", "api/messages", "api/stop",
                "api/control/scope"}) {
            HttpResponse<String> denied = path.equals("api/status")
                    ? get(uri, path, gameToken, null)
                    : post(uri, path, gameToken, origin(uri), gameToken, "application/json", "{}");
            check(denied.statusCode() == 403, "Game token cannot access panel route " + path);
        }
        check(post(uri, "api/game/actions", panelToken, null, null, "application/json",
                        "{\"actions\":[]}").statusCode() == 403,
                "Panel bearer cannot submit direct game actions");
        check(get(uri, "api/game/state", gameToken, null).statusCode() == 200
                        && !get(uri, "api/status", panelToken, null).body().contains(gameToken),
                "Game state is native-accessible while the token is absent from panel status");

        HttpResponse<String> nativeLease = gamePost(uri, "api/game/control/session", gameToken, null, null, "{}");
        check(nativeLease.statusCode() == 202 && !nativeLease.body().contains("csrf")
                        && !JsonParser.parseString(nativeLease.body()).getAsJsonObject().get("ok").getAsBoolean()
                        && nativeLease.headers().firstValue("Access-Control-Allow-Origin").isEmpty(),
                "Native loopback clients need no Origin or CSRF header, receive no CORS grant, and cannot lease without a world");

        JsonObject limited = JsonParser.parseString(post(uri, "api/control/scope", panelToken, origin(uri), panelToken,
                "application/json", "{\"scope\":\"limited\"}").body()).getAsJsonObject();
        check(limited.get("ok").getAsBoolean()
                        && limited.getAsJsonObject("scope").get("mode").getAsString().equals("limited"),
                "The panel can save limited scope when fields are omitted");
        JsonObject all = JsonParser.parseString(post(uri, "api/control/scope", panelToken, origin(uri), panelToken,
                "application/json", "{\"scope\":\"all\"}").body()).getAsJsonObject();
        check(all.get("ok").getAsBoolean() && all.getAsJsonObject("scope").get("mode").getAsString().equals("all"),
                "The panel can save all scope without passing control to the game token");
        check(post(uri, "api/game/scope", gameToken, null, null, "application/json",
                        "{\"scope\":\"all\"}").statusCode() == 403,
                "The game token cannot change observation scope");
        check(service.status().getAsJsonObject("apiAccess").get("scope").getAsString().equals("all"),
                "Panel scope updates use the same live service state");

        JsonObject worldSnapshot = JsonParser.parseString("""
                {"available":true,"mode":"singleplayer","gameMode":"survival","dimension":"minecraft:overworld"}
                """).getAsJsonObject();
        setServiceField(service, "fullSnapshotJson", worldSnapshot.toString());
        setServiceField(service, "connection", "singleplayer");
        var paused = AIControlService.class.getDeclaredField("paused");
        paused.setAccessible(true);
        paused.setBoolean(service, true);
        HttpResponse<String> limitedWorldScope = post(uri, "api/control/scope", panelToken, origin(uri), panelToken,
                "application/json", "{\"scope\":\"limited\",\"fields\":[\"world\"]}");
        check(limitedWorldScope.statusCode() == 200, "The panel can limit the external snapshot to fields unrelated to control safety");
        JsonObject scopedState = JsonParser.parseString(get(uri, "api/game/state", gameToken, null).body()).getAsJsonObject();
        check(scopedState.getAsJsonObject("snapshot").has("dimension")
                        && !scopedState.getAsJsonObject("snapshot").has("gameMode")
                        && !scopedState.getAsJsonObject("snapshot").has("mode")
                        && scopedState.getAsJsonObject("control").get("canAcquireLease").getAsBoolean(),
                "Lease availability is checked against internal safety state without exposing fields excluded by scope");

        JsonObject firstLeaseResponse = JsonParser.parseString(
                gamePost(uri, "api/game/control/session", gameToken, null, null, "{}").body()).getAsJsonObject();
        check(firstLeaseResponse.get("ok").getAsBoolean(), "A paused singleplayer survival session can acquire a lease");
        String firstControlToken = firstLeaseResponse.getAsJsonObject("data").get("controlToken").getAsString();
        JsonObject observeAction = JsonParser.parseString(validPlan()).getAsJsonObject().getAsJsonArray("actions").get(0).getAsJsonObject();
        JsonObject actionRequest = new JsonObject();
        JsonArray observeActions = new JsonArray();
        observeActions.add(observeAction);
        actionRequest.add("actions", observeActions);
        JsonObject acceptedBatch = JsonParser.parseString(gamePost(uri, "api/game/actions", gameToken, null,
                firstControlToken, actionRequest.toString()).body()).getAsJsonObject();
        check(acceptedBatch.get("ok").getAsBoolean(), "A valid direct action is accepted only with its active lease token");
        JsonObject releaseFirst = JsonParser.parseString(gamePost(uri, "api/game/control/release", gameToken, null,
                firstControlToken, "{}").body()).getAsJsonObject();
        check(releaseFirst.get("ok").getAsBoolean(), "The lease holder can release the active control session");

        JsonObject secondLeaseResponse = JsonParser.parseString(
                gamePost(uri, "api/game/control/session", gameToken, null, null, "{}").body()).getAsJsonObject();
        String secondControlToken = secondLeaseResponse.getAsJsonObject("data").get("controlToken").getAsString();
        JsonObject oldTokenAction = JsonParser.parseString(gamePost(uri, "api/game/actions", gameToken, null,
                firstControlToken, actionRequest.toString()).body()).getAsJsonObject();
        JsonObject oldTokenRelease = JsonParser.parseString(gamePost(uri, "api/game/control/release", gameToken, null,
                firstControlToken, "{}").body()).getAsJsonObject();
        check(!oldTokenAction.get("ok").getAsBoolean() && !oldTokenRelease.get("ok").getAsBoolean()
                        && JsonParser.parseString(get(uri, "api/game/state", gameToken, null).body())
                        .getAsJsonObject().getAsJsonObject("control").get("leaseActive").getAsBoolean(),
                "A released lease token cannot submit actions or release a later holder's lease");
        check(JsonParser.parseString(gamePost(uri, "api/game/control/release", gameToken, null,
                secondControlToken, "{}").body()).getAsJsonObject().get("ok").getAsBoolean(),
                "The current lease remains operable after old-token requests are rejected");
    }

    private static void setServiceField(AIControlService service, String name, Object value) throws Exception {
        var field = AIControlService.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }

    private static HttpResponse<String> gamePost(URI uri, String path, String gameToken, String origin,
                                                 String leaseToken, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri.resolve(path))
                .header("Authorization", "Bearer " + gameToken)
                .header("Content-Type", "application/json");
        if (origin != null) request.header("Origin", origin);
        if (leaseToken != null) request.header("X-Basalt-Control-Session", leaseToken);
        return CLIENT.send(request.POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static void configuration(URI uri, String token) throws Exception {
        JsonObject config = new JsonObject();
        config.addProperty("endpoint", "https://example.invalid/v1");
        config.addProperty("model", "http-test-model");
        config.addProperty("key", "test-credential-never-use-for-network");
        config.addProperty("clearKey", false);
        config.addProperty("profile", "");
        config.addProperty("userAgent", "BasaltHttpTest/1.0");
        config.addProperty("title", "Basalt HTTP test");
        config.addProperty("referer", "");
        config.addProperty("extraHeaderName", "");
        config.addProperty("extraHeaderValue", "");
        HttpResponse<String> saved = post(uri, "api/config", token, origin(uri), token, "application/json", config.toString());
        JsonObject status = JsonParser.parseString(saved.body()).getAsJsonObject();
        check(saved.statusCode() == 200 && status.get("configured").getAsBoolean(), "Configuration success returns configured status");
        check(!status.has("ok") && "http-test-model".equals(status.get("model").getAsString()), "The UI must accept the existing status response contract");
        check(!saved.body().contains("test-credential-never-use-for-network") && !status.has("key")
                        && "chat_completions".equals(status.get("protocol").getAsString()),
                "Configuration never echoes credentials and legacy clients default to Chat Completions");
        config.addProperty("key", "");
        config.addProperty("clearKey", true);
        JsonObject cleared = JsonParser.parseString(post(uri, "api/config", token, origin(uri), token,
                "application/json", config.toString()).body()).getAsJsonObject();
        check(!cleared.get("configured").getAsBoolean(), "Clearing credentials changes configured state");
    }

    private static void executionModes(URI uri, String token) throws Exception {
        HttpResponse<String> invalid = post(uri, "api/tasks", token, origin(uri), token, "application/json",
                "{\"goal\":\"test\",\"consent\":true,\"autonomous\":\"true\"}");
        check(invalid.statusCode() == 400, "Execution mode must be a boolean");
        HttpResponse<String> automatic = post(uri, "api/tasks", token, origin(uri), token, "application/json",
                "{\"goal\":\"test without a configured model\",\"consent\":true,\"autonomous\":true}");
        JsonObject automaticTask = JsonParser.parseString(automatic.body()).getAsJsonObject().getAsJsonObject("data");
        check(automatic.statusCode() == 202 && automaticTask.get("autonomous").getAsBoolean()
                && automaticTask.get("maxSteps").getAsInt() == 100, "The HTTP API retains explicit autonomous mode");
        JsonObject legacyTask = JsonParser.parseString(post(uri, "api/tasks", token, origin(uri), token, "application/json",
                "{\"goal\":\"legacy client\",\"consent\":true}").body()).getAsJsonObject().getAsJsonObject("data");
        check(!legacyTask.get("autonomous").getAsBoolean() && legacyTask.get("maxSteps").getAsInt() == 10,
                "Existing callers retain manual confirmation unless autonomy is explicitly selected");
        check(post(uri, "api/stop", token, origin(uri), token, "application/json", "{}").statusCode() == 200,
                "Emergency stop remains available for autonomous tasks");
    }

    private static void modelLibrary(URI uri, String token) throws Exception {
        String existingId = JsonParser.parseString(get(uri, "api/status", token, null).body())
                .getAsJsonObject().get("activeModelId").getAsString();
        JsonObject first = new JsonObject();
        first.addProperty("id", existingId);
        first.addProperty("name", "日常模型");
        first.addProperty("endpoint", "https://example.invalid/v1");
        first.addProperty("model", "library-model-a");
        first.addProperty("key", "model-library-secret");
        first.addProperty("clearKey", false);
        first.addProperty("profile", "");
        first.addProperty("userAgent", "BasaltHttpTest/1.0");
        first.addProperty("title", "Basalt HTTP test");
        first.addProperty("referer", "");
        first.addProperty("extraHeaderName", "");
        first.addProperty("extraHeaderValue", "");
        HttpResponse<String> savedFirst = post(uri, "api/models", token, origin(uri), token,
                "application/json", first.toString());
        JsonObject firstStatus = JsonParser.parseString(savedFirst.body()).getAsJsonObject();
        String firstId = firstStatus.get("activeModelId").getAsString();
        check(savedFirst.statusCode() == 200 && firstStatus.getAsJsonArray("models").size() == 1,
                "The model library stores a named model profile");
        check(!savedFirst.body().contains("model-library-secret") && !savedFirst.body().contains("apiKey"),
                "The model library never returns saved API credentials");

        JsonObject second = first.deepCopy();
        second.remove("id");
        second.addProperty("name", "快速模型");
        second.addProperty("model", "library-model-b");
        second.addProperty("key", "model-library-secret-b");
        second.addProperty("protocol", "responses");
        JsonObject secondStatus = JsonParser.parseString(post(uri, "api/models", token, origin(uri), token,
                "application/json", second.toString()).body()).getAsJsonObject();
        String secondId = secondStatus.get("activeModelId").getAsString();
        JsonObject firstModelProfile = findModel(secondStatus, firstId);
        JsonObject savedSecond = findModel(secondStatus, secondId);
        check(secondStatus.getAsJsonArray("models").size() == 2 && !secondId.equals(firstId)
                        && "chat_completions".equals(firstModelProfile.get("protocol").getAsString())
                        && "responses".equals(savedSecond.get("protocol").getAsString()),
                "Model profiles persist explicit protocols and legacy entries default to Chat Completions");

        HttpResponse<String> selected = post(uri, "api/models/select", token, origin(uri), token,
                "application/json", "{\"id\":\"" + firstId + "\"}");
        JsonObject selectedStatus = JsonParser.parseString(selected.body()).getAsJsonObject();
        check(selectedStatus.get("activeModelId").getAsString().equals(firstId)
                        && selectedStatus.get("model").getAsString().equals("library-model-a")
                        && selectedStatus.get("protocol").getAsString().equals("chat_completions"),
                "Selecting a model activates its own endpoint, protocol, and model settings");

        HttpResponse<String> selectedSecond = post(uri, "api/models/select", token, origin(uri), token,
                "application/json", "{\"id\":\"" + secondId + "\"}");
        JsonObject selectedSecondStatus = JsonParser.parseString(selectedSecond.body()).getAsJsonObject();
        check(selectedSecondStatus.get("activeModelId").getAsString().equals(secondId)
                        && selectedSecondStatus.get("protocol").getAsString().equals("responses"),
                "Switching model profiles restores the selected Responses protocol");

        HttpResponse<String> removed = post(uri, "api/models/remove", token, origin(uri), token,
                "application/json", "{\"id\":\"" + secondId + "\"}");
        check(JsonParser.parseString(removed.body()).getAsJsonObject().getAsJsonArray("models").size() == 1,
                "Removing a model also removes it from the active model list");
    }

    private static JsonObject findModel(JsonObject status, String id) {
        for (var entry : status.getAsJsonArray("models")) {
            JsonObject model = entry.getAsJsonObject();
            if (id.equals(model.get("id").getAsString())) return model;
        }
        throw new AssertionError("Expected configured model was missing");
    }

    private static void modelConnectionTest(URI uri, String token, AIControlService service) throws Exception {
        AtomicReference<JsonObject> capturedRequest = new AtomicReference<>();
        AtomicReference<String> capturedAuthorization = new AtomicReference<>();
        AtomicReference<String> capturedProfile = new AtomicReference<>();
        AtomicReference<String> capturedUserAgent = new AtomicReference<>();
        AtomicReference<String> capturedTitle = new AtomicReference<>();
        AtomicReference<String> capturedReferer = new AtomicReference<>();
        AtomicReference<String> capturedModelsAuthorization = new AtomicReference<>();
        AtomicReference<String> capturedModelsApiKey = new AtomicReference<>();
        AtomicReference<JsonObject> capturedResponsesRequest = new AtomicReference<>();
        AtomicReference<String> capturedResponsesAccept = new AtomicReference<>();
        AtomicReference<String> capturedResponsesAuthorization = new AtomicReference<>();
        AtomicReference<String> capturedResponsesUserAgent = new AtomicReference<>();
        AtomicReference<JsonObject> capturedAnthropicRequest = new AtomicReference<>();
        AtomicReference<String> capturedAnthropicApiKey = new AtomicReference<>();
        AtomicReference<String> capturedAnthropicVersion = new AtomicReference<>();
        AtomicReference<String> capturedAnthropicAuthorization = new AtomicReference<>();
        AtomicInteger chatRequests = new AtomicInteger();
        AtomicInteger responsesRequests = new AtomicInteger();
        AtomicInteger anthropicRequests = new AtomicInteger();
        AtomicInteger responseStatus = new AtomicInteger(200);
        AtomicReference<String> responseBody = new AtomicReference<>(validCompletion());
        AtomicReference<String> responseContentType = new AtomicReference<>("application/json");
        HttpServer probe = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            probe.createContext("/v1/chat/completions", exchange -> {
                chatRequests.incrementAndGet();
                capturedRequest.set(JsonParser.parseString(new String(
                        exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject());
                capturedAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                capturedProfile.set(exchange.getRequestHeaders().getFirst("X-Client-Profile"));
                capturedUserAgent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
                capturedTitle.set(exchange.getRequestHeaders().getFirst("X-Title"));
                capturedReferer.set(exchange.getRequestHeaders().getFirst("HTTP-Referer"));
                byte[] body = responseBody.get().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", responseContentType.get());
                exchange.sendResponseHeaders(responseStatus.get(), body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            probe.createContext("/v1/responses", exchange -> {
                responsesRequests.incrementAndGet();
                capturedResponsesRequest.set(JsonParser.parseString(new String(
                        exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject());
                capturedResponsesAccept.set(exchange.getRequestHeaders().getFirst("Accept"));
                capturedResponsesAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                capturedResponsesUserAgent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
                byte[] body = responseBody.get().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", responseContentType.get());
                exchange.sendResponseHeaders(responseStatus.get(), body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            probe.createContext("/v1/messages", exchange -> {
                anthropicRequests.incrementAndGet();
                capturedAnthropicRequest.set(JsonParser.parseString(new String(
                        exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject());
                capturedAnthropicApiKey.set(exchange.getRequestHeaders().getFirst("x-api-key"));
                capturedAnthropicVersion.set(exchange.getRequestHeaders().getFirst("anthropic-version"));
                capturedAnthropicAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                byte[] body = responseBody.get().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(responseStatus.get(), body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            probe.createContext("/v1/models", exchange -> {
                capturedModelsAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                capturedModelsApiKey.set(exchange.getRequestHeaders().getFirst("x-api-key"));
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
            });
            probe.createContext("/disconnected/models", exchange -> {
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
            });
            probe.createContext("/disconnected/chat/completions", exchange -> exchange.close());
            probe.createContext("/long/", exchange -> {
                exchange.getRequestBody().readAllBytes();
                byte[] bytes = "{\"error\":{\"code\":\"client_not_allowed\"}}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(403, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            probe.start();

            JsonObject before = service.status();
            JsonObject request = new JsonObject();
            request.addProperty("id", before.get("activeModelId").getAsString());
            request.addProperty("endpoint", "http://127.0.0.1:" + probe.getAddress().getPort() + "/v1");
            request.addProperty("model", "connection-test-model");
            request.addProperty("key", ""); // Editing an existing model reuses its saved credential.
            request.addProperty("profile", "basalt-client");
            request.addProperty("userAgent", "BasaltConnectionTest/1.0");
            request.addProperty("title", "Basalt connection test");
            request.addProperty("referer", "https://example.invalid/");
            request.addProperty("extraHeaderName", "");
            request.addProperty("extraHeaderValue", "");

            request.addProperty("protocol", "auto");
            HttpResponse<String> automaticProtocol = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            JsonObject automaticProtocolResult = JsonParser.parseString(automaticProtocol.body()).getAsJsonObject();
            check(!automaticProtocolResult.get("ok").getAsBoolean() && chatRequests.get() == 0,
                    "Automatic protocol selection is invalid and cannot send a model request");
            request.remove("protocol");

            HttpResponse<String> tested = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            JsonObject result = JsonParser.parseString(tested.body()).getAsJsonObject();
            check(tested.statusCode() == 200 && result.get("ok").getAsBoolean(),
                    "The model connection probe succeeds without saving the edited fields");
            check("Bearer model-library-secret".equals(capturedAuthorization.get()),
                    "The connection probe reuses an existing key when the input is blank");
            check("Bearer model-library-secret".equals(capturedModelsAuthorization.get()),
                    "The auxiliary models endpoint probe uses the configured credential");
            check("basalt-client".equals(capturedProfile.get())
                            && "BasaltConnectionTest/1.0".equals(capturedUserAgent.get())
                            && "Basalt connection test".equals(capturedTitle.get())
                            && "https://example.invalid/".equals(capturedReferer.get()),
                    "The connection probe applies the configured request identity headers");
            JsonObject body = capturedRequest.get();
            check(body != null && "connection-test-model".equals(body.get("model").getAsString())
                            && body.getAsJsonArray("messages").size() == 1
                            && body.has("response_format")
                            && "json_schema".equals(body.getAsJsonObject("response_format").get("type").getAsString())
                            && body.getAsJsonArray("messages").get(0).getAsJsonObject()
                            .get("content").getAsString().contains("Do not return an empty actions array")
                            && body.getAsJsonArray("messages").get(0).getAsJsonObject()
                            .get("content").getAsString().contains("\"type\":\"observe\"")
                            && !body.get("stream").getAsBoolean()
                            && !body.toString().contains("observation"),
                    "The probe explicitly requests an observe action, disables streaming, and sends no game observations");
            JsonObject actionSchema = body.getAsJsonObject("response_format").getAsJsonObject("json_schema")
                    .getAsJsonObject("schema").getAsJsonObject("properties").getAsJsonObject("actions");
            check(actionSchema.get("minItems").getAsInt() == 1,
                    "The requested schema requires the same nonempty action list as local validation");
            String prompt = body.getAsJsonArray("messages").get(0).getAsJsonObject().get("content").getAsString();
            AIControlService.ModelDecision example = AIControlService.parseDecision(prompt.substring(prompt.indexOf('{')));
            check(example.actions().size() == 1 && "observe".equals(example.actions().getFirst().type())
                            && example.messageIntents().isEmpty() && example.researchQueries().isEmpty(),
                    "The connection-test example itself passes the real planner and action validation");
            JsonObject after = service.status();
            check(after.get("task").isJsonNull() && after.getAsJsonArray("queue").isEmpty()
                            && after.getAsJsonArray("conversation").isEmpty()
                            && before.get("model").getAsString().equals(after.get("model").getAsString()),
                    "The connection probe does not create tasks, messages, or alter the selected model");
            check(!tested.body().contains("model-library-secret"), "Connection test responses never expose credentials");

            responseBody.set("{\"choices\":[{\"message\":{\"content\":\"plain text\"}}]}");
            HttpResponse<String> incompatible = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            String incompatibleMessage = JsonParser.parseString(incompatible.body()).getAsJsonObject()
                    .get("error").getAsString();
            check(incompatibleMessage.contains("JSON Schema") && incompatibleMessage.contains("规划 JSON")
                            && !incompatibleMessage.contains("plain text"),
                    "Plain text responses get a safe, specific schema diagnostic without echoing model content");

            responseBody.set(validCompletion("{\"summary\":\"Done.\",\"decision\":\"Observe.\","
                    + "\"message_intents\":[],\"research_queries\":[],\"actions\":[]}"));
            HttpResponse<String> emptyActions = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            String emptyActionsMessage = JsonParser.parseString(emptyActions.body()).getAsJsonObject()
                    .get("error").getAsString();
            check(emptyActionsMessage.contains("1–10 个动作") && emptyActionsMessage.contains("observe 动作"),
                    "Empty plans explain that even no-op results need an observe action");

            responseBody.set("{\"choices\":[{" +
                    "\"message\":{\"content\":null,\"refusal\":\"Request blocked\"}}]}");
            HttpResponse<String> refusal = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            String refusalMessage = JsonParser.parseString(refusal.body()).getAsJsonObject()
                    .get("error").getAsString();
            check(refusalMessage.contains("拒绝") && !refusalMessage.contains("Request blocked"),
                    "Chat Completions refusals are identified without echoing response content");

            responseBody.set("{\"choices\":[{" +
                    "\"finish_reason\":\"length\",\"message\":{\"content\":\"truncated\"}}]}");
            HttpResponse<String> truncatedCompletion = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            String truncatedMessage = JsonParser.parseString(truncatedCompletion.body()).getAsJsonObject()
                    .get("error").getAsString();
            check(truncatedMessage.contains("截断") && truncatedMessage.contains("finish_reason=length"),
                    "Length-limited Chat Completions responses have a specific diagnostic");

            responseBody.set("<html>model-library-secret</html>");
            HttpResponse<String> nonJson = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            String nonJsonMessage = JsonParser.parseString(nonJson.body()).getAsJsonObject().get("error").getAsString();
            check(nonJsonMessage.contains("JSON 对象") && nonJsonMessage.contains("HTTP 200")
                            && !nonJson.body().contains("model-library-secret"),
                    "Non-JSON responses identify the envelope failure without exposing raw error pages");

            responseBody.set(validResponses());
            HttpResponse<String> wrongEnvelope = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            String wrongEnvelopeMessage = JsonParser.parseString(wrongEnvelope.body()).getAsJsonObject()
                    .get("error").getAsString();
            check(wrongEnvelopeMessage.contains("choices") && wrongEnvelopeMessage.contains("Chat Completions"),
                    "Mismatched protocol envelopes identify the missing field without switching protocols");

            responseBody.set("data: {\"secret\":\"model-library-secret\"}\n\ndata: [DONE]\n\n");
            responseContentType.set("text/event-stream; charset=utf-8");
            HttpResponse<String> unexpectedStream = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            String streamMessage = JsonParser.parseString(unexpectedStream.body()).getAsJsonObject()
                    .get("error").getAsString();
            check(streamMessage.contains("SSE") && streamMessage.contains("stream=false")
                            && !unexpectedStream.body().contains("model-library-secret"),
                    "Unexpected streaming responses are diagnosed without echoing event content");
            responseContentType.set("application/json");

            String endpoint = request.get("endpoint").getAsString();
            request.addProperty("endpoint", "http://127.0.0.1:" + probe.getAddress().getPort() + "/disconnected");
            HttpResponse<String> disconnected = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            String disconnectedMessage = JsonParser.parseString(disconnected.body()).getAsJsonObject()
                    .get("error").getAsString();
            check(disconnectedMessage.contains("网络连接") && !disconnectedMessage.contains("JSON Schema"),
                    "A connection closed before response headers is a transport error, not a schema failure");
            request.addProperty("endpoint", endpoint);

            responseStatus.set(401);
            responseBody.set("{\"error\":{\"message\":\"Model not found; Authorization: Bearer model-library-secret\"}}");
            HttpResponse<String> rejected = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            JsonObject rejectedResult = JsonParser.parseString(rejected.body()).getAsJsonObject();
            String rejectionMessage = rejectedResult.get("error").getAsString();
            check(!rejectedResult.get("ok").getAsBoolean() && rejectionMessage.contains("HTTP 401")
                            && rejectionMessage.contains("Chat Completions") && rejectionMessage.contains("POST /v1/chat/completions")
                            && rejectionMessage.contains("Model not found") && rejectionMessage.contains("认证方式")
                            && rejectionMessage.contains("GET /models 探测：HTTP 200")
                            && !rejected.body().contains("model-library-secret"),
                    "Connection failures include upstream and endpoint diagnostics while redacting credentials");

            responseBody.set("{\"error\":{\"message\":\"" + "x".repeat(500) + "\"}}");
            HttpResponse<String> oversizedDiagnostic = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            String boundedMessage = JsonParser.parseString(oversizedDiagnostic.body()).getAsJsonObject()
                    .get("error").getAsString();
            check(boundedMessage.length() <= 600, "Upstream error diagnostics and request paths are length limited");

            request.addProperty("endpoint", "http://127.0.0.1:" + probe.getAddress().getPort()
                    + "/long/model-library-secret/" + "p".repeat(380));
            HttpResponse<String> deniedClient = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            String deniedClientMessage = JsonParser.parseString(deniedClient.body()).getAsJsonObject().get("error").getAsString();
            check(deniedClientMessage.contains("error.code=client_not_allowed")
                            && deniedClientMessage.contains("当前客户端") && deniedClientMessage.contains("POST /long/")
                            && deniedClientMessage.length() <= 600 && !deniedClient.body().contains("model-library-secret")
                            && !deniedClientMessage.contains("p".repeat(101)),
                    "Client restrictions are explained and even long credential-bearing paths are bounded and redacted");
            request.addProperty("endpoint", endpoint);

            responseStatus.set(400);
            responseBody.set("{\"error\":{\"message\":\"Responses protocol is required\"}}");
            request.addProperty("protocol", "responses");
            int chatRequestsBeforeResponsesFailure = chatRequests.get();
            HttpResponse<String> responsesRejected = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            JsonObject responsesRejectedResult = JsonParser.parseString(responsesRejected.body()).getAsJsonObject();
            check(!responsesRejectedResult.get("ok").getAsBoolean()
                            && responsesRejectedResult.get("error").getAsString().contains("HTTP 400")
                            && responsesRejectedResult.get("error").getAsString().contains("OpenAI Responses")
                            && responsesRejectedResult.get("error").getAsString().contains("POST /v1/responses")
                            && responsesRequests.get() == 1 && chatRequests.get() == chatRequestsBeforeResponsesFailure,
                    "The selected Responses protocol is used once without falling back to Chat Completions");

            responseStatus.set(200);
            responseBody.set(validResponses());
            HttpResponse<String> responsesTested = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            JsonObject responsesResult = JsonParser.parseString(responsesTested.body()).getAsJsonObject();
            JsonObject responsesBody = capturedResponsesRequest.get();
            check(responsesTested.statusCode() == 200 && responsesResult.get("ok").getAsBoolean()
                            && responsesBody != null && responsesBody.has("input") && !responsesBody.has("messages")
                            && responsesBody.get("stream").getAsBoolean() && !responsesBody.get("store").getAsBoolean()
                            && responsesBody.getAsJsonObject("text").getAsJsonObject("format")
                            .get("type").getAsString().equals("json_schema")
                            && "Bearer model-library-secret".equals(capturedModelsAuthorization.get())
                            && "Bearer model-library-secret".equals(capturedResponsesAuthorization.get())
                            && "BasaltConnectionTest/1.0".equals(capturedResponsesUserAgent.get())
                            && capturedResponsesAccept.get().contains("text/event-stream")
                            && capturedResponsesAccept.get().contains("application/json")
                            && !responsesBody.has("instructions") && !responsesBody.toString().contains("observation"),
                    "Responses alone requests SSE with unchanged identity and still accepts standard non-stream JSON");

            responseContentType.set("text/event-stream; charset=utf-8");
            String realFormatStream = validResponsesStream();
            check(realFormatStream.getBytes(StandardCharsets.UTF_8).length > 32 * 1024,
                    "The successful SSE fixture exceeds the final-response byte budget with progress events");
            responseBody.set(realFormatStream);
            HttpResponse<String> streamed = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            check(JsonParser.parseString(streamed.body()).getAsJsonObject().get("ok").getAsBoolean()
                            && !streamed.body().contains("unsafe-model-text"),
                    "A real-format 103-event stream uses only the completed envelope, ignoring repeated progress copies");

            String completed = completedEvent(validResponses());
            String[][] streamFailures = {
                    {"event: response.failed\ndata: {\"type\":\"response.failed\",\"response\":{\"error\":{\"message\":\"unsafe-model-text model-library-secret\"}}}\n\n", "失败"},
                    {"data: {\"type\":\"response.incomplete\",\"response\":{\"status\":\"incomplete\"}}\n\n", "未完成"},
                    {"event: error\ndata: {\"type\":\"error\",\"message\":\"unsafe-model-text model-library-secret\"}\n\n", "失败"},
                    {"data: [DONE]\n\n", "response.completed"},
                    {"data: {\"type\":\"response.output_text.delta\",\"delta\":\"unsafe-model-text\"}\n\n", "response.completed"},
                    {completed.substring(0, completed.length() - 1), "response.completed"},
                    {"data: {bad JSON model-library-secret}\n\n", "JSON 对象"},
                    {"data: {\"type\":12}\n\n", "type"},
                    {"data: {\"type\":\"response.completed\",\"response\":true}\n\n", "response 对象"},
                    {completed.replace("\"status\":\"completed\"", "\"status\":7"), "response.status"},
                    {completed.replace("\"status\":\"completed\"", "\"status\":\"incomplete\""), "response.status"},
                    {completed.replace("\"status\":\"completed\"", "\"status\":\"completed\",\"error\":{\"message\":\"unsafe-model-text model-library-secret\"}"), "服务错误"},
                    {completed.replace("\"type\":\"output_text\"", "\"type\":\"refusal\""), "拒绝"},
                    {completedEvent("{\"status\":\"completed\",\"output\":[{\"type\":\"message\",\"role\":\"assistant\",\"content\":[{\"type\":\"output_text\",\"text\":12}]}]}"), "类型"},
                    {completedEvent("{\"status\":\"completed\",\"output\":[{\"type\":\"message\",\"role\":\"assistant\",\"content\":[{\"type\":\"output_text\",\"text\":\"unsafe-model-text\"}]}]}"), "JSON Schema"},
                    {completed.replace("\"role\":\"assistant\"", "\"status\":\"incomplete\",\"role\":\"assistant\""), "截断"},
                    {":" + "x".repeat(AIControlResponsesStream.MAX_STREAM_BYTES) + "\n\n" + completed, "总大小"},
                    {completedEvent("{\"status\":\"completed\",\"output\":[],\"padding\":\"" + "x".repeat(33 * 1024) + "\"}"), "大小限制"}
            };
            for (String[] failure : streamFailures) {
                responseBody.set(failure[0]);
                int count = responsesRequests.get();
                HttpResponse<String> invalidStream = post(uri, "api/models/test", token, origin(uri), token,
                        "application/json", request.toString());
                JsonObject invalidResult = JsonParser.parseString(invalidStream.body()).getAsJsonObject();
                check(!invalidResult.get("ok").getAsBoolean()
                                && invalidResult.get("error").getAsString().contains(failure[1])
                                && invalidResult.get("error").getAsString().length() <= 600
                                && !invalidStream.body().contains("unsafe-model-text")
                                && !invalidStream.body().contains("model-library-secret")
                                && responsesRequests.get() == count + 1 && chatRequests.get() == chatRequestsBeforeResponsesFailure
                                && anthropicRequests.get() == 0,
                        "Invalid SSE fails safely without switching the explicitly selected Responses protocol: " + failure[1]);
            }
            check(before.equals(service.status()), "Responses probes leave tasks, conversation and all saved model settings untouched");
            responseContentType.set("application/json");

            responseBody.set(validAnthropic());
            request.addProperty("protocol", "anthropic_messages");
            HttpResponse<String> anthropicTested = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            JsonObject anthropicResult = JsonParser.parseString(anthropicTested.body()).getAsJsonObject();
            JsonObject anthropicBody = capturedAnthropicRequest.get();
            check(anthropicTested.statusCode() == 200 && anthropicResult.get("ok").getAsBoolean()
                            && anthropicRequests.get() == 1 && anthropicBody != null
                            && anthropicBody.has("messages") && anthropicBody.get("max_tokens").getAsInt() == 8192
                            && !anthropicBody.get("stream").getAsBoolean()
                            && anthropicBody.getAsJsonObject("output_config").getAsJsonObject("format")
                            .get("type").getAsString().equals("json_schema")
                            && !anthropicBody.toString().contains("maxItems")
                            && "model-library-secret".equals(capturedAnthropicApiKey.get())
                            && "2023-06-01".equals(capturedAnthropicVersion.get())
                            && capturedAnthropicAuthorization.get() == null
                            && "model-library-secret".equals(capturedModelsApiKey.get()),
                    "Anthropic Messages requests use Claude authentication and structured output");

            responseBody.set(validAnthropic("max_tokens"));
            HttpResponse<String> truncatedAnthropic = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            check(JsonParser.parseString(truncatedAnthropic.body()).getAsJsonObject().get("error").getAsString()
                            .contains("stop_reason=max_tokens"),
                    "Anthropic output cut off at the token limit is rejected");

            responseBody.set(validAnthropic("refusal"));
            HttpResponse<String> refusedAnthropic = post(uri, "api/models/test", token, origin(uri), token,
                    "application/json", request.toString());
            check(JsonParser.parseString(refusedAnthropic.body()).getAsJsonObject().get("error").getAsString()
                            .contains("拒绝"),
                    "Anthropic refusal responses are not accepted as plans");
        } finally {
            probe.stop(0);
        }
    }

    private static void responseBodyLifetime() throws Exception {
        for (String mode : new String[]{"noDeadline", "interrupt", "close"}) {
            CountDownLatch headers = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            CountDownLatch finished = new CountDownLatch(1);
            AtomicReference<Throwable> failure = new AtomicReference<>();
            HttpServer upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            try (var service = new AIControlService(null)) {
                upstream.createContext("/v1/responses", exchange -> {
                    try {
                        exchange.getRequestBody().readAllBytes();
                        exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                        exchange.sendResponseHeaders(200, 0);
                        exchange.getResponseBody().write(": headers already received\n\n".getBytes(StandardCharsets.UTF_8));
                        exchange.getResponseBody().flush();
                        headers.countDown();
                        release.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    } finally {
                        exchange.close();
                    }
                });
                upstream.start();
                service.configure("http://127.0.0.1:" + upstream.getAddress().getPort() + "/v1", "test-model",
                        "loopback-only-secret".toCharArray(), false, "", "BasaltSseTest/1.0", "", "", "", "", "responses");
                var configField = AIControlService.class.getDeclaredField("modelConfig");
                configField.setAccessible(true);
                Object config = configField.get(service);
                var requestModel = AIControlService.class.getDeclaredMethod("requestModel", config.getClass(),
                        JsonArray.class, String.class);
                requestModel.setAccessible(true);
                Thread reader = new Thread(() -> {
                    try {
                        requestModel.invoke(service, config, new JsonArray(), null);
                        failure.set(new AssertionError("A stalled SSE stream was accepted"));
                    } catch (InvocationTargetException expected) {
                        failure.set(expected.getCause());
                    } catch (ReflectiveOperationException unexpected) {
                        failure.set(unexpected);
                    } finally {
                        finished.countDown();
                    }
                }, "Basalt-SSE-Lifetime-Test");
                reader.setDaemon(true);
                reader.start();
                try {
                    check(headers.await(2, TimeUnit.SECONDS), "The body-lifetime fixture sends headers before stalling");
                    if (mode.equals("noDeadline")) {
                        check(!finished.await(300, TimeUnit.MILLISECONDS),
                                "A stalled model response remains pending rather than expiring on an application deadline");
                        reader.interrupt();
                    }
                    if (mode.equals("interrupt")) reader.interrupt();
                    if (mode.equals("close")) service.close();
                    check(finished.await(2, TimeUnit.SECONDS), "SSE reads stop promptly on " + mode);
                    check(failure.get() instanceof InterruptedException,
                            "Post-header SSE stalls stop only when explicitly interrupted or the service closes: "
                                    + mode + " (" + failure.get() + ")");
                } finally {
                    release.countDown();
                    reader.interrupt();
                    reader.join(2000);
                }
                service.close();
                var deadlines = AIControlService.class.getDeclaredField("modelReadTimeouts");
                deadlines.setAccessible(true);
                check(((java.util.concurrent.ScheduledThreadPoolExecutor) deadlines.get(service)).isShutdown(),
                        "Service close shuts down its shared body watchdog executor");
                var bodies = AIControlService.class.getDeclaredField("modelResponseBodies");
                bodies.setAccessible(true);
                check(((java.util.Set<?>) bodies.get(service)).isEmpty(), "No active response body remains after close");
            } finally {
                release.countDown();
                upstream.stop(0);
            }
        }
    }

    private static void planningCancellation() throws Exception {
        for (String stage : new String[]{"headers", "body"}) {
            for (String mode : new String[]{"pause", "stop", "close"}) {
                CountDownLatch stalled = new CountDownLatch(1);
                CountDownLatch release = new CountDownLatch(1);
                CountDownLatch serverFinished = new CountDownLatch(1);
                AtomicInteger requests = new AtomicInteger();
                HttpServer upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                try (var service = new AIControlService(null)) {
                    upstream.createContext("/v1/responses", exchange -> {
                        try {
                            requests.incrementAndGet();
                            exchange.getRequestBody().readAllBytes();
                            if (stage.equals("body")) {
                                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                                exchange.sendResponseHeaders(200, 0);
                                exchange.getResponseBody().write(": body stalled\n\n".getBytes(StandardCharsets.UTF_8));
                                exchange.getResponseBody().flush();
                            }
                            stalled.countDown();
                            release.await(5, TimeUnit.SECONDS);
                            if (stage.equals("headers")) {
                                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                                exchange.sendResponseHeaders(200, 0);
                            }
                            exchange.getResponseBody().write(completedEvent(validResponses()).getBytes(StandardCharsets.UTF_8));
                        } catch (java.io.IOException ignored) {
                            // Cancellation is expected to close the connection before this late completion.
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        } finally {
                            exchange.close();
                            serverFinished.countDown();
                        }
                    });
                    upstream.start();
                    service.configure("http://127.0.0.1:" + upstream.getAddress().getPort() + "/v1", "test-model",
                            "loopback-only-secret".toCharArray(), false, "", "BasaltCancelTest/1.0", "", "", "", "", "responses");
                    var plannerField = AIControlService.class.getDeclaredField("planner");
                    plannerField.setAccessible(true);
                    var planner = (java.util.concurrent.ExecutorService) plannerField.get(service);
                    service.submitTask("invented loopback-only planning goal", true);
                    check(stalled.await(2, TimeUnit.SECONDS), "Production planning reaches the stalled " + stage + " fixture");
                    var taskField = AIControlService.class.getDeclaredField("task");
                    taskField.setAccessible(true);
                    var task = (AIControlService.Task) taskField.get(service);
                    var oldPlan = task.plannerFuture;
                    if (mode.equals("pause")) service.requestPause(true);
                    else if (mode.equals("stop")) service.requestEmergencyStop();
                    else service.close();
                    if (mode.equals("close")) {
                        check(planner.awaitTermination(2, TimeUnit.SECONDS), "Closing promptly terminates planning blocked at " + stage);
                    } else {
                        CountDownLatch drained = new CountDownLatch(1);
                        planner.execute(drained::countDown);
                        check(drained.await(2, TimeUnit.SECONDS), "The planner worker is available promptly after " + mode + " at " + stage);
                    }
                    check(oldPlan.isCancelled() && task.actions.isEmpty()
                                    && (mode.equals("pause") ? "paused".equals(task.state) : "cancelled".equals(task.state)),
                            "Pause, emergency stop and close cancel the actual in-flight planning future without accepting actions");
                    JsonArray before = service.status().getAsJsonArray("conversation").deepCopy();
                    release.countDown();
                    check(serverFinished.await(2, TimeUnit.SECONDS), "The fixture releases its late model response");
                    check(before.equals(service.status().getAsJsonArray("conversation")) && task.actions.isEmpty()
                                    && before.asList().stream().noneMatch(event -> "error".equals(event.getAsJsonObject().get("kind").getAsString()))
                                    && requests.get() == 1,
                            "Cancelled and late planning never adds errors, revives actions or retries another protocol");
                } finally {
                    release.countDown();
                    upstream.stop(0);
                }
            }
        }
    }

    private static String validResponsesStream() {
        StringBuilder stream = new StringBuilder(": keep-alive\r\n\r\n");
        stream.append("event: response.created\r\ndata: {\"type\":\"response.created\",\"sequence_number\":0,\"response\":{\"status\":\"in_progress\"}}\r\n\r\n");
        for (int index = 0; index < 100; index++) {
            JsonObject delta = new JsonObject();
            delta.addProperty("type", "response.output_text.delta");
            delta.addProperty("sequence_number", index + 1);
            delta.addProperty("output_index", 0);
            delta.addProperty("content_index", 0);
            delta.addProperty("item_id", "msg_test");
            delta.addProperty("delta", "unsafe-model-text".repeat(24));
            stream.append("event: response.output_text.delta\r\ndata: ").append(delta).append("\r\n\r\n");
        }
        JsonObject response = JsonParser.parseString(validResponses()).getAsJsonObject();
        JsonObject done = new JsonObject();
        done.addProperty("type", "response.output_item.done");
        done.addProperty("sequence_number", 101);
        done.addProperty("output_index", 0);
        done.add("item", response.getAsJsonArray("output").get(0));
        stream.append("event: response.output_item.done\r\ndata: ").append(done).append("\r\n\r\n");
        stream.append("event: response.completed\r\ndata: {\"type\":\"response.completed\",\"sequence_number\":102,\r\n")
                .append("data: \"response\":").append(response).append("}\r\n\r\n");
        return stream.toString();
    }

    private static String completedEvent(String response) {
        return "event: response.completed\ndata: {\"type\":\"response.completed\",\"response\":" + response + "}\n\n";
    }

    private static String validCompletion() {
        return validCompletion(validPlan());
    }

    private static String validCompletion(String content) {
        JsonObject message = new JsonObject();
        message.addProperty("content", content);
        JsonObject choice = new JsonObject();
        choice.add("message", message);
        JsonArray choices = new JsonArray();
        choices.add(choice);
        JsonObject completion = new JsonObject();
        completion.add("choices", choices);
        return completion.toString();
    }

    private static String validResponses() {
        JsonObject text = new JsonObject();
        text.addProperty("type", "output_text");
        text.addProperty("text", validPlan());
        JsonArray content = new JsonArray();
        content.add(text);
        JsonObject message = new JsonObject();
        message.addProperty("type", "message");
        message.addProperty("role", "assistant");
        message.add("content", content);
        JsonArray output = new JsonArray();
        output.add(message);
        JsonObject response = new JsonObject();
        response.addProperty("status", "completed");
        response.add("output", output);
        return response.toString();
    }

    private static String validAnthropic() {
        return validAnthropic("end_turn");
    }

    private static String validAnthropic(String stopReason) {
        JsonObject text = new JsonObject();
        text.addProperty("type", "text");
        text.addProperty("text", validPlan());
        JsonArray content = new JsonArray();
        content.add(text);
        JsonObject response = new JsonObject();
        response.addProperty("stop_reason", stopReason);
        response.add("content", content);
        return response.toString();
    }

    private static String validPlan() {
        JsonObject decision = new JsonObject();
        decision.addProperty("summary", "Test connection succeeded.");
        decision.addProperty("decision", "No game action was requested.");
        decision.add("message_intents", new JsonArray());
        decision.add("research_queries", new JsonArray());
        JsonObject observe = new JsonObject();
        observe.addProperty("type", "observe");
        observe.addProperty("forward", 0);
        observe.addProperty("strafe", 0);
        observe.addProperty("ticks", 0);
        observe.addProperty("yawDelta", 0);
        observe.addProperty("pitchDelta", 0);
        observe.addProperty("targetX", 0);
        observe.addProperty("targetY", 0);
        observe.addProperty("targetZ", 0);
        observe.addProperty("entityId", 0);
        observe.addProperty("sourceSlot", 0);
        observe.addProperty("targetSlot", 0);
        observe.addProperty("itemId", "");
        observe.addProperty("recipeId", "");
        JsonArray actions = new JsonArray();
        actions.add(observe);
        decision.add("actions", actions);
        return decision.toString();
    }

    private static HttpResponse<String> get(URI uri, String path, String token, String origin) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri.resolve(path)).timeout(Duration.ofSeconds(3)).GET();
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (origin != null) request.header("Origin", origin);
        return CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> post(URI uri, String path, String token, String origin,
                                            String csrf, String type, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri.resolve(path)).timeout(Duration.ofSeconds(3))
                .header("Authorization", "Bearer " + token).header("Content-Type", type);
        if (origin != null) request.header("Origin", origin);
        if (csrf != null) request.header("X-Basalt-CSRF", csrf);
        return CLIENT.send(request.POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String origin(URI uri) {
        return uri.toString().substring(0, uri.toString().length() - 1);
    }

    private static String capture(String value, String regex) {
        var matcher = Pattern.compile(regex).matcher(value);
        if (!matcher.find()) throw new AssertionError("Expected page attribute was missing");
        return matcher.group(1);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
