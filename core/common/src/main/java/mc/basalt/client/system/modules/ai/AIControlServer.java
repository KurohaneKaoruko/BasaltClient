package mc.basalt.client.system.modules.ai;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.regex.Pattern;

/** Loopback-only HTTP server for the AI task panel. It never sends secrets to the browser. */
final class AIControlServer implements AutoCloseable {
    private static final Gson GSON = new Gson();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int PORT = 8765;
    static final URI UI_URI = URI.create("http://127.0.0.1:" + PORT + "/");
    private static final int MAX_BODY = 32 * 1024;
    private static final Pattern HEADER_NAME = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]{1,64}");
    private static final Pattern SAFE_HEADER_VALUE = Pattern.compile("[^\\r\\n\\u0000-\\u001F\\u007F]{0,512}");
    private static final Pattern MODEL = Pattern.compile("[A-Za-z0-9._:/-]{1,128}");
    private static final Pattern PROFILE = Pattern.compile("[A-Za-z0-9._-]{0,64}");
    private static final Set<String> RELAY_HEADERS = Set.of("x-title", "http-referer", "x-openrouter-title");
    private static final Map<String, UiResource> UI_RESOURCES = Map.of(
            "/styles.css", new UiResource("styles.css", "text/css; charset=utf-8"),
            "/app.js", new UiResource("app.js", "text/javascript; charset=utf-8"),
            "/favicon.svg", new UiResource("favicon.svg", "image/svg+xml"));

    private final AIControlService service;
    private final String token;
    private final String gameApiToken;
    private final int listenPort;
    private final Map<String, String> uiAssets = new HashMap<>();
    private String indexHtml;
    private HttpServer server;
    private ExecutorService webExecutor;

    AIControlServer(AIControlService service) {
        this(service, PORT);
    }

    AIControlServer(AIControlService service, int listenPort) {
        this.service = service;
        this.listenPort = listenPort;
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        RANDOM.nextBytes(bytes);
        gameApiToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    void start() throws IOException {
        indexHtml = readUiResource("index.html");
        for (var entry : UI_RESOURCES.entrySet()) {
            uiAssets.put(entry.getKey(), readUiResource(entry.getValue().fileName));
        }
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), listenPort), 0);
        webExecutor = new java.util.concurrent.ThreadPoolExecutor(2, 4, 30, java.util.concurrent.TimeUnit.SECONDS,
                new java.util.concurrent.ArrayBlockingQueue<>(32), r -> {
                    Thread thread = new Thread(r, "Basalt-AI-WebUI");
                    thread.setDaemon(true);
                    return thread;
                }, new java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy());
        server.setExecutor(webExecutor);
        server.createContext("/", new Handler());
        server.start();
        System.out.println("Basalt AI Control UI: " + listeningUri());
    }

    URI listeningUri() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
    }

    @Override
    public void close() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (webExecutor != null) {
            webExecutor.shutdownNow();
            webExecutor = null;
        }
    }

    private static String readUiResource(String fileName) throws IOException {
        try (InputStream input = AIControlServer.class.getResourceAsStream("/assets/basalt-client/ai/" + fileName)) {
            if (input == null) throw new IOException("Missing AI panel resource: " + fileName);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private record UiResource(String fileName, String contentType) {}

    private final class Handler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            try {
                if (!isLocal(exchange)) {
                    send(exchange, 403, "{\"ok\":false,\"error\":\"forbidden\"}", "application/json");
                    return;
                }
                String path = URI.create(exchange.getRequestURI().toString()).getPath();
                String method = exchange.getRequestMethod();
                if ("GET".equals(method) && "/".equals(path)) {
                    if (!validOrigin(exchange)) {
                        send(exchange, 403, "forbidden", "text/plain; charset=utf-8");
                        return;
                    }
                    String nonce = randomNonce();
                    exchange.getResponseHeaders().set("Content-Security-Policy", "default-src 'none'; style-src 'self'; script-src 'nonce-" + nonce + "'; img-src 'self'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'");
                    exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
                    send(exchange, 200, indexHtml.replace("__TOKEN__", token).replace("__NONCE__", nonce), "text/html; charset=utf-8");
                    return;
                }
                UiResource resource = UI_RESOURCES.get(path);
                if ("GET".equals(method) && resource != null && validOrigin(exchange)) {
                    send(exchange, 200, uiAssets.get(path), resource.contentType);
                    return;
                }
                if ("POST".equals(method) && "/api/game/token".equals(path)) {
                    if (!isAuthorized(exchange) || !isSameOrigin(exchange) || !csrfValid(exchange)
                            || !isJsonRequest(exchange)) {
                        send(exchange, 403, "{\"ok\":false,\"error\":\"forbidden\"}", "application/json");
                        return;
                    }
                    readJson(exchange);
                    JsonObject tokenResult = new JsonObject();
                    tokenResult.addProperty("ok", true);
                    tokenResult.addProperty("token", gameApiToken);
                    sendJson(exchange, 200, tokenResult);
                    return;
                }
                if (path.startsWith("/api/game/")) {
                    if (!gameApiRoute(path) || !isGameAuthorized(exchange) || !validOrigin(exchange)) {
                        send(exchange, 403, "{\"ok\":false,\"error\":\"forbidden\"}", "application/json");
                        return;
                    }
                    boolean browserRequest = exchange.getRequestHeaders().getFirst("Origin") != null;
                    if ("POST".equals(method) && (!isJsonRequest(exchange)
                            || browserRequest && !isSameOrigin(exchange))) {
                        send(exchange, 403, "{\"ok\":false,\"error\":\"forbidden\"}", "application/json");
                        return;
                    }
                    if (handleGameRequest(exchange, path, method)) return;
                    send(exchange, 404, "{\"ok\":false,\"error\":\"not_found\"}", "application/json");
                    return;
                }
                if (!isAuthorized(exchange) || !validOrigin(exchange)) {
                    send(exchange, 403, "{\"ok\":false,\"error\":\"forbidden\"}", "application/json");
                    return;
                }
                if ("POST".equals(method) && (!isJsonRequest(exchange)
                        || !isSameOrigin(exchange) || !csrfValid(exchange))) {
                    send(exchange, 403, "{\"ok\":false,\"error\":\"csrf\"}", "application/json");
                    return;
                }
                if ("GET".equals(method) && "/api/status".equals(path)) {
                    sendJson(exchange, 200, service.status());
                    return;
                }
                if ("POST".equals(method) && "/api/control/scope".equals(path)) {
                    JsonObject request = readJson(exchange);
                    String scope = string(request, "scope");
                    java.util.List<String> fields = null;
                    if (request.has("fields")) {
                        if (!request.get("fields").isJsonArray()) throw new IllegalArgumentException("invalid fields");
                        fields = new java.util.ArrayList<>();
                        for (var field : request.getAsJsonArray("fields")) {
                            if (!field.isJsonPrimitive() || !field.getAsJsonPrimitive().isString()) {
                                throw new IllegalArgumentException("invalid fields");
                            }
                            fields.add(field.getAsString());
                        }
                    }
                    if ("all".equals(scope) && fields == null) fields = java.util.List.of();
                    sendJson(exchange, 200, service.updateGameAccessScope(scope, fields));
                    return;
                }
                if ("POST".equals(method) && "/api/config".equals(path)) {
                    sendJson(exchange, 200, configure(readJson(exchange)));
                    return;
                }
                if ("POST".equals(method) && "/api/models".equals(path)) {
                    sendJson(exchange, 200, configure(readJson(exchange), true));
                    return;
                }
                if ("POST".equals(method) && "/api/models/test".equals(path)) {
                    sendJson(exchange, 200, testModel(readJson(exchange)));
                    return;
                }
                if ("POST".equals(method) && "/api/models/select".equals(path)) {
                    sendJson(exchange, 200, service.selectModel(string(readJson(exchange), "id")));
                    return;
                }
                if ("POST".equals(method) && "/api/models/remove".equals(path)) {
                    sendJson(exchange, 200, service.removeModel(string(readJson(exchange), "id")));
                    return;
                }
                if ("POST".equals(method) && "/api/execution-mode".equals(path)) {
                    JsonObject request = readJson(exchange);
                    if (!request.keySet().equals(Set.of("mode"))) throw new IllegalArgumentException("invalid mode request");
                    sendJson(exchange, 200, service.executionMode(string(request, "mode")));
                    return;
                }
                if ("POST".equals(method) && "/api/scripts".equals(path)) {
                    JsonObject request = readJson(exchange);
                    if (!request.keySet().equals(Set.of("kind", "radius", "limit", "seconds"))
                            && !request.keySet().equals(Set.of("kind", "radius", "limit", "seconds", "mining"))) throw new IllegalArgumentException("invalid script request");
                    for (String key : Set.of("radius", "limit", "seconds")) {
                        if (!request.get(key).isJsonPrimitive() || !request.getAsJsonPrimitive(key).isNumber()
                                || !request.get(key).getAsString().matches("[0-9]{1,5}")) throw new IllegalArgumentException("invalid script number");
                    }
                    if (request.has("mining") && !request.get("mining").isJsonObject()) throw new IllegalArgumentException("invalid mining settings");
                    sendJson(exchange, 202, service.submitScript(string(request, "kind"), request.get("radius").getAsInt(), request.get("limit").getAsInt(), request.get("seconds").getAsInt(), request.has("mining") ? request.getAsJsonObject("mining") : null));
                    return;
                }
                if ("GET".equals(method) && "/api/mining-ores".equals(path)) {
                    sendJson(exchange, 200, service.miningCatalog()); return;
                }
                if ("GET".equals(method) && "/api/scripts/catalog".equals(path)) {
                    sendJson(exchange, 200, service.scriptCatalog()); return;
                }
                if ("POST".equals(method) && "/api/tasks".equals(path)) {
                    JsonObject request = readJson(exchange);
                    String goal = string(request, "goal");
                    if (goal == null || goal.isBlank() || goal.length() > 2000
                            || !request.has("consent") || !request.get("consent").isJsonPrimitive()
                            || !request.getAsJsonPrimitive("consent").isBoolean()
                            || !request.get("consent").getAsBoolean()
                            || request.has("autonomous") && (!request.get("autonomous").isJsonPrimitive()
                            || !request.getAsJsonPrimitive("autonomous").isBoolean())) {
                        sendJson(exchange, 400, error("任务目标长度必须为 1-2000。"));
                    } else {
                        sendJson(exchange, 202, service.submitTask(goal.trim(),
                                request.has("autonomous") && request.get("autonomous").getAsBoolean()));
                    }
                    return;
                }
                if ("POST".equals(method) && "/api/messages".equals(path)) {
                    JsonObject request = readJson(exchange);
                    String text = string(request, "message");
                    String intent = string(request, "intent");
                    if (text == null || text.isBlank() || text.length() > 2000
                            || intent != null && !Set.of("auto", "task").contains(intent)
                            || !request.has("consent") || !request.get("consent").isJsonPrimitive()
                            || !request.getAsJsonPrimitive("consent").isBoolean() || !request.get("consent").getAsBoolean()
                            || !request.has("autonomous") || !request.get("autonomous").isJsonPrimitive()
                            || !request.getAsJsonPrimitive("autonomous").isBoolean()) {
                        sendJson(exchange, 400, error("消息须为 1-2000 字，且需指定发送方式和数据发送同意。"));
                    } else {
                        sendJson(exchange, 202, service.sendMessage(text.trim(), intent == null ? "auto" : intent,
                                request.get("autonomous").getAsBoolean()));
                    }
                    return;
                }
                if ("POST".equals(method) && "/api/pause".equals(path)) {
                    JsonObject request = readJson(exchange);
                    if (!request.has("paused") || !request.get("paused").isJsonPrimitive()
                            || !request.getAsJsonPrimitive("paused").isBoolean()) {
                        sendJson(exchange, 400, error("暂停状态须为布尔值。"));
                    } else {
                        sendJson(exchange, 200, service.requestPause(request.get("paused").getAsBoolean()));
                    }
                    return;
                }
                if ("POST".equals(method) && "/api/stop".equals(path)) {
                    sendJson(exchange, 200, service.requestEmergencyStop());
                    return;
                }
                String prefix = "/api/tasks/";
                if ("POST".equals(method) && path.startsWith(prefix) && path.endsWith("/confirm")) {
                    String id = path.substring(prefix.length(), path.length() - "/confirm".length());
                    if (!id.matches("[0-9a-fA-F-]{36}")) {
                        sendJson(exchange, 400, error("任务标识无效。"));
                    } else {
                        sendJson(exchange, 200, service.confirm(id));
                    }
                    return;
                }
                send(exchange, 404, "{\"ok\":false,\"error\":\"not_found\"}", "application/json");
            } catch (IllegalArgumentException badRequest) {
                send(exchange, 400, "{\"ok\":false,\"error\":\"bad_request\"}", "application/json");
            } catch (Exception failure) {
                send(exchange, 500, "{\"ok\":false,\"error\":\"internal_error\"}", "application/json");
            } finally {
                exchange.close();
            }
        }
    }

    private JsonObject configure(JsonObject request) {
        return configure(request, false);
    }

    private JsonObject configure(JsonObject request, boolean multipleModels) {
        String endpoint = string(request, "endpoint");
        String model = string(request, "model");
        String key = string(request, "key");
        String profile = string(request, "profile");
        String userAgent = string(request, "userAgent");
        String title = string(request, "title");
        String referer = string(request, "referer");
        String extraHeaderName = string(request, "extraHeaderName");
        String extraHeaderValue = string(request, "extraHeaderValue");
        String protocol = string(request, "protocol");
        if (protocol == null) protocol = "chat_completions";
        boolean clearKey = request.has("clearKey") && request.get("clearKey").isJsonPrimitive()
                && request.getAsJsonPrimitive("clearKey").isBoolean() && request.get("clearKey").getAsBoolean();
        if (!validModelInput(endpoint, model, key, profile, userAgent, title, referer,
                extraHeaderName, extraHeaderValue)) {
            return error("模型地址、模型名称、客户端标识或请求头无效；请勿包含换行或控制字符。");
        }
        if (!extraHeaderName.isEmpty() && !"X-OpenRouter-Title".equalsIgnoreCase(extraHeaderName)) {
            return error("额外请求头不在允许列表中。");
        }
        if (multipleModels) {
            String id = request.has("id") ? string(request, "id") : "";
            String name = string(request, "name");
            return service.configureModel(id, name, endpoint, model, key.toCharArray(), clearKey,
                    profile, userAgent, title, referer, extraHeaderName, extraHeaderValue, protocol);
        }
        return service.configure(endpoint, model, key.toCharArray(), clearKey, profile, userAgent,
                title, referer, extraHeaderName, extraHeaderValue, protocol);
    }

    private JsonObject testModel(JsonObject request) {
        String id = string(request, "id");
        String endpoint = string(request, "endpoint");
        String model = string(request, "model");
        String key = string(request, "key");
        String profile = string(request, "profile");
        String userAgent = string(request, "userAgent");
        String title = string(request, "title");
        String referer = string(request, "referer");
        String extraHeaderName = string(request, "extraHeaderName");
        String extraHeaderValue = string(request, "extraHeaderValue");
        String protocol = string(request, "protocol");
        if (protocol == null) protocol = "chat_completions";
        if (id == null || !id.isEmpty() && !id.matches("[0-9a-fA-F-]{36}")
                || !validModelInput(endpoint, model, key, profile, userAgent, title, referer,
                extraHeaderName, extraHeaderValue)
                || !extraHeaderName.isEmpty() && !"X-OpenRouter-Title".equalsIgnoreCase(extraHeaderName)) {
            return error("模型连接参数无效；请检查地址、模型名称和请求标识。");
        }
        return service.testModel(id, endpoint, model, key.toCharArray(), profile, userAgent,
                title, referer, extraHeaderName, extraHeaderValue, protocol);
    }

    private static boolean validModelInput(String endpoint, String model, String key, String profile,
                                          String userAgent, String title, String referer,
                                          String extraHeaderName, String extraHeaderValue) {
        return endpoint != null && model != null && key != null && profile != null && userAgent != null
                && title != null && referer != null && extraHeaderName != null && extraHeaderValue != null
                && endpoint.length() <= 512 && isHttpEndpoint(endpoint)
                && MODEL.matcher(model).matches() && PROFILE.matcher(profile).matches()
                && validHeader("User-Agent", userAgent) && userAgent.length() <= 512
                && validHeader("X-Title", title) && title.length() <= 512
                && validHeader("HTTP-Referer", referer) && referer.length() <= 512
                && (extraHeaderName.isEmpty() || HEADER_NAME.matcher(extraHeaderName).matches()
                && RELAY_HEADERS.contains(extraHeaderName.toLowerCase(Locale.ROOT)))
                && validHeader(extraHeaderName.isEmpty() ? "X-Title" : extraHeaderName, extraHeaderValue)
                && key.length() <= 4096 && key.chars().noneMatch(character -> character < 0x20 || character == 0x7f);
    }

    private boolean isAuthorized(HttpExchange exchange) {
        String supplied = bearer(exchange.getRequestHeaders());
        return constantTimeEquals(token, supplied);
    }

    private boolean isGameAuthorized(HttpExchange exchange) {
        return constantTimeEquals(gameApiToken, bearer(exchange.getRequestHeaders()));
    }

    private static boolean gameApiRoute(String path) {
        return Set.of("/api/game/capabilities", "/api/game/state", "/api/game/control/session",
                "/api/game/control/release", "/api/game/actions").contains(path)
                || path.matches("/api/game/actions/[0-9a-fA-F-]{36}");
    }

    private boolean handleGameRequest(HttpExchange exchange, String path, String method) throws IOException {
        if ("GET".equals(method) && "/api/game/capabilities".equals(path)) {
            sendJson(exchange, 200, service.externalCapabilities());
            return true;
        }
        if ("GET".equals(method) && "/api/game/state".equals(path)) {
            sendJson(exchange, 200, service.gameState());
            return true;
        }
        if ("POST".equals(method) && "/api/game/control/session".equals(path)) {
            readJson(exchange); // Require an explicit JSON request even though there are no options.
            sendJson(exchange, 202, service.acquireExternalControl());
            return true;
        }
        if ("POST".equals(method) && "/api/game/control/release".equals(path)) {
            readJson(exchange);
            sendJson(exchange, 200, service.releaseExternalControl(controlSession(exchange)));
            return true;
        }
        if ("POST".equals(method) && "/api/game/actions".equals(path)) {
            JsonObject request = readJson(exchange);
            if (!request.has("actions") || !request.get("actions").isJsonArray()) {
                sendJson(exchange, 400, error("actions 必须是受支持的动作数组。"));
            } else {
                sendJson(exchange, 202,
                        service.submitExternalActions(controlSession(exchange), request.getAsJsonArray("actions")));
            }
            return true;
        }
        String actionPrefix = "/api/game/actions/";
        if ("GET".equals(method) && path.startsWith(actionPrefix)) {
            String actionId = path.substring(actionPrefix.length());
            if (!actionId.matches("[0-9a-fA-F-]{36}")) {
                sendJson(exchange, 400, error("控制动作标识无效。"));
            } else {
                sendJson(exchange, 200, service.externalActionStatus(controlSession(exchange), actionId));
            }
            return true;
        }
        return false;
    }

    private static String bearer(Headers headers) {
        String value = headers.getFirst("Authorization");
        if (value == null || !value.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        return value.substring(7).trim();
    }

    private boolean isLocal(HttpExchange exchange) {
        InetAddress remote = exchange.getRemoteAddress().getAddress();
        if (remote == null || !remote.isLoopbackAddress()) return false;
        String host = exchange.getRequestHeaders().getFirst("Host");
        if (host == null) return false;
        String normalized = host.toLowerCase(Locale.ROOT);
        int port = server.getAddress().getPort();
        return normalized.equals("127.0.0.1:" + port) || normalized.equals("localhost:" + port)
                || normalized.equals("[::1]:" + port);
    }

    private static boolean isHttpEndpoint(String value) {
        try {
            URI uri = URI.create(value);
            return ("https".equalsIgnoreCase(uri.getScheme())
                    || "http".equalsIgnoreCase(uri.getScheme()) && isLoopbackHost(uri.getHost()))
                    && uri.getUserInfo() == null && uri.getHost() != null && uri.getFragment() == null
                    && uri.getQuery() == null && (uri.getPath() == null || !uri.getPath().contains(".."));
        } catch (IllegalArgumentException failure) {
            return false;
        }
    }

    private static boolean validHeader(String name, String value) {
        return HEADER_NAME.matcher(name).matches() && SAFE_HEADER_VALUE.matcher(value).matches();
    }

    private static boolean isLoopbackHost(String host) {
        return "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "::1".equals(host);
    }

    private static boolean validOrigin(HttpExchange exchange) {
        String origin = exchange.getRequestHeaders().getFirst("Origin");
        return origin == null || isSameOrigin(exchange);
    }

    private static boolean isSameOrigin(HttpExchange exchange) {
        String origin = exchange.getRequestHeaders().getFirst("Origin");
        String host = exchange.getRequestHeaders().getFirst("Host");
        return origin != null && host != null && ("http://" + host).equalsIgnoreCase(origin);
    }

    private boolean csrfValid(HttpExchange exchange) {
        String csrf = exchange.getRequestHeaders().getFirst("X-Basalt-CSRF");
        return constantTimeEquals(token, csrf);
    }

    private static String controlSession(HttpExchange exchange) {
        String token = exchange.getRequestHeaders().getFirst("X-Basalt-Control-Session");
        return token != null && token.matches("[0-9a-fA-F-]{36}") ? token : null;
    }

    private static boolean isJsonRequest(HttpExchange exchange) {
        String type = exchange.getRequestHeaders().getFirst("Content-Type");
        return type != null && type.split(";", 2)[0].trim().equalsIgnoreCase("application/json");
    }

    private static String randomNonce() {
        byte[] nonce = new byte[16];
        RANDOM.nextBytes(nonce);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(nonce);
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        return actual != null && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }

    private static JsonObject readJson(HttpExchange exchange) throws IOException {
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("application/json")) {
            throw new IllegalArgumentException("json required");
        }
        String length = exchange.getRequestHeaders().getFirst("Content-Length");
        if (length != null && Long.parseLong(length) > MAX_BODY) {
            throw new IllegalArgumentException("body too large");
        }
        try (InputStream body = exchange.getRequestBody()) {
            byte[] bytes = body.readNBytes(MAX_BODY + 1);
            if (bytes.length > MAX_BODY) throw new IllegalArgumentException("body too large");
            JsonObject result = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            if (result.size() > 16) throw new IllegalArgumentException("too many fields");
            return result;
        } catch (RuntimeException failure) {
            throw new IllegalArgumentException("invalid json", failure);
        }
    }

    private static String string(JsonObject object, String field) {
        if (!object.has(field) || !object.get(field).isJsonPrimitive() || !object.getAsJsonPrimitive(field).isString()) {
            return null;
        }
        return object.get(field).getAsString();
    }

    private static JsonObject error(String message) {
        JsonObject result = new JsonObject();
        result.addProperty("ok", false);
        result.addProperty("error", message);
        return result;
    }

    private static void sendJson(HttpExchange exchange, int status, JsonObject data) throws IOException {
        send(exchange, status, GSON.toJson(data), "application/json; charset=utf-8");
    }

    private static void send(HttpExchange exchange, int status, String body, String contentType) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }
}
