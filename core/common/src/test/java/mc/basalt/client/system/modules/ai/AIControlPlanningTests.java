package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;

/** Production planning entrypoint checks with an in-memory transport; never calls an external API. */
public final class AIControlPlanningTests {
    private static final String SECRET = "invented-planning-secret";
    private static final String UNSAFE = "Bearer " + SECRET + " raw-model-response request-content\n" + "x".repeat(2000);
    private static int checks;

    private AIControlPlanningTests() { }

    public static void main(String[] args) throws Exception {
        planningHasNoFixedDeadline();
        for (var invalid : List.of("null", "-1", "5.2", "true", "2147483648", "{}")) {
            var response = JsonParser.parseString("{usage:{input_tokens:" + invalid + "}}").getAsJsonObject();
            check(AIControlService.reportedInputTokens(response) == 0, "Malformed usage is ignored");
        }
        transportFailures();
        internalFailures();
        apiDiagnostics();
        stalePlans();
        System.out.println("AIControl planning checks passed: " + checks);
    }

    private static void planningHasNoFixedDeadline() throws Exception {
        for (AIControlModelProtocol protocol : AIControlModelProtocol.values()) {
            JsonObject response = JsonParser.parseString(envelope(protocol, decision())).getAsJsonObject();
            JsonObject usage = new JsonObject();
            usage.addProperty(protocol == AIControlModelProtocol.CHAT_COMPLETIONS ? "prompt_tokens" : "input_tokens", 9234);
            response.add("usage", usage);
            var client = new FakeClient(request -> stream(response.toString()));
            try (var service = configured(client, protocol)) {
                var task = currentTask(service);
                plan(service, task);
                var memory = ((AIControlConversation) field("conversation").get(service)).memoryState();
                check(memory.getAsJsonObject("compaction").get("lastInputTokens").getAsInt() == 9234, "Real planning path preserves reported usage");
                HttpRequest sent = client.requests.get(0);
                check(client.requests.size() == 1 && sent.timeout().isEmpty()
                                && sent.uri().toString().equals(protocol.endpoint("http://127.0.0.1:1/v1")),
                        "The real planning entrypoint has no fixed request deadline and uses the selected protocol once");
                check("completed_unverified".equals(task.state) && task.steps == 0,
                        "A validated observe-only response still completes planning without executing actions");
            }
        }
    }

    private static void transportFailures() throws Exception {
        Exception[] failures = {new IOException(UNSAFE), new InterruptedException(UNSAFE), new IllegalStateException(UNSAFE)};
        String[] expected = {"网络连接或响应读取失败", "已取消", "内部错误"};
        for (int index = 0; index < failures.length; index++) {
            Exception failure = failures[index];
            failure.initCause(new IOException(UNSAFE));
            var client = new FakeClient(request -> {
                if (failure instanceof IOException io) throw io;
                if (failure instanceof InterruptedException interrupted) throw interrupted;
                throw (RuntimeException) failure;
            });
            try (var service = configured(client, AIControlModelProtocol.RESPONSES)) {
                var task = currentTask(service);
                boolean interrupted;
                try {
                    plan(service, task);
                } finally {
                    interrupted = Thread.interrupted();
                }
                check(task.message.contains(expected[index]) && safe(task.message) && task.actions.isEmpty(),
                        "Planning categorizes failures without exposing exception text, causes, or model/request content");
                check(failure instanceof InterruptedException
                                ? interrupted && "cancelled".equals(task.state) && errorCount(service) == 0
                                : !interrupted && "failed".equals(task.state) && errorCount(service) == 1,
                        "Interruptions preserve the flag and cancel without errors; other failures produce one safe error");
            }
        }
        check(AIControlService.planningFailureMessage(new IOException("Research did not finish"),
                        AIControlModelProtocol.RESPONSES).contains("网络连接"),
                "Internal failure classification uses explicit types rather than untrusted exception messages");
        var client = new FakeClient(request -> new InputStream() {
            @Override public int read() throws IOException { throw new IOException(UNSAFE); }
        });
        client.contentType = "text/event-stream";
        try (var service = configured(client, AIControlModelProtocol.RESPONSES)) {
            var task = currentTask(service);
            plan(service, task);
            check(task.message.contains("网络连接或响应读取失败") && safe(task.message),
                    "An SSE body transport failure keeps the transport category without echoing its exception");
        }
    }

    private static void internalFailures() throws Exception {
        for (AIControlService.PlanningFailure reason : AIControlService.PlanningFailure.values()) {
            var failure = new AIControlService.PlanningException(reason);
            failure.initCause(new IOException(UNSAFE));
            String message = AIControlService.planningFailureMessage(failure, AIControlModelProtocol.RESPONSES);
            check(safe(message) && !message.equals(AIControlService.planningFailureMessage(new IOException(UNSAFE),
                            AIControlModelProtocol.RESPONSES)),
                    "Known planning failures have fixed safe diagnostics distinct from transport failures");
        }
        JsonObject mismatch = decision();
        mismatch.getAsJsonArray("message_intents").add("guide");
        assertInternalFailure(mismatch, 0, "message_intents", 1);
        JsonObject research = decision();
        research.getAsJsonArray("research_queries").add("generic item recipe");
        assertInternalFailure(research, 12, "资料查询次数", 1);
        assertInternalFailure(research, 0, "限定研究轮次", 4);
    }

    private static void assertInternalFailure(JsonObject response, int researchCount, String expected,
                                              int expectedModelCalls) throws Exception {
        var client = new FakeClient(request -> {
            if (!"127.0.0.1".equals(request.uri().getHost())) throw new IOException(UNSAFE);
            return stream(envelope(AIControlModelProtocol.RESPONSES, response));
        });
        try (var service = configured(client, AIControlModelProtocol.RESPONSES)) {
            var task = currentTask(service);
            task.researchQueryCount = researchCount;
            plan(service, task);
            check("failed".equals(task.state) && task.message.contains(expected) && safe(task.message)
                            && task.actions.isEmpty() && errorCount(service) == 1,
                    "The real planning path reports a safe, specific internal failure before accepting actions");
            check(client.requests.stream().filter(request -> "127.0.0.1".equals(request.uri().getHost())).count()
                            == expectedModelCalls,
                    "Research count and turn limits stop the actual planning loop at the expected request");
        }
    }

    private static void apiDiagnostics() throws Exception {
        var client = new FakeClient(request -> stream("{\"error\":{\"message\":\"Model denied; Bearer " + SECRET + "\"}}"));
        client.status = 401;
        try (var service = configured(client, AIControlModelProtocol.RESPONSES)) {
            Object config = field("modelConfig").get(service);
            var requestModel = AIControlService.class.getDeclaredMethod("requestModel", config.getClass(),
                    JsonArray.class, String.class);
            requestModel.setAccessible(true);
            Exception diagnostic;
            try {
                requestModel.invoke(service, config, new JsonArray(), null);
                throw new AssertionError("An HTTP rejection was accepted");
            } catch (InvocationTargetException expected) {
                diagnostic = (Exception) expected.getCause();
            }
            var task = currentTask(service);
            plan(service, task);
            check(task.message.equals(diagnostic.getMessage()) && task.message.contains("HTTP 401")
                            && task.message.contains("OpenAI Responses") && task.message.contains("POST /v1/responses")
                            && task.message.contains("Model denied") && task.message.contains("已隐藏") && safe(task.message),
                    "Planning preserves the exact existing sanitized ModelApiException diagnostic");
        }
    }

    private static void stalePlans() throws Exception {
        for (boolean success : new boolean[]{false, true}) {
            var reference = new AtomicReference<AIControlService.Task>();
            var client = new FakeClient(request -> {
                reference.get().revision++;
                if (!success) throw new IOException(UNSAFE);
                return stream(envelope(AIControlModelProtocol.RESPONSES, decision()));
            });
            try (var service = configured(client, AIControlModelProtocol.RESPONSES)) {
                var task = currentTask(service);
                reference.set(task);
                String before = task.message;
                plan(service, task);
                check("planning".equals(task.state) && before.equals(task.message) && task.actions.isEmpty()
                                && service.status().getAsJsonArray("conversation").isEmpty(),
                        "Late failures and successful plans from an obsolete revision cannot add events or revive actions");
            }
        }
    }

    private static AIControlService configured(FakeClient client, AIControlModelProtocol protocol) throws Exception {
        var service = new AIControlService(null);
        service.configure("http://127.0.0.1:1/v1", "test-model", SECRET.toCharArray(), false,
                "", "BasaltPlanningTest/1.0", "", "", "", "", protocol.id);
        field("httpClient").set(service, client);
        return service;
    }

    private static AIControlService.Task currentTask(AIControlService service) throws Exception {
        var task = new AIControlService.Task("test", "invented goal", System.currentTimeMillis(), true);
        field("task").set(service, task);
        return task;
    }

    private static void plan(AIControlService service, AIControlService.Task task) throws Exception {
        var plan = AIControlService.class.getDeclaredMethod("plan", AIControlService.Task.class, long.class);
        plan.setAccessible(true);
        plan.invoke(service, task, task.revision);
    }

    private static Field field(String name) throws Exception {
        Field field = AIControlService.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static long errorCount(AIControlService service) {
        return service.status().getAsJsonArray("conversation").asList().stream()
                .filter(event -> "error".equals(event.getAsJsonObject().get("kind").getAsString())).count();
    }

    private static boolean safe(String message) {
        return message.length() <= 600 && !message.contains(SECRET) && !message.contains("raw-model-response")
                && !message.contains("request-content") && !message.contains("java.") && !message.contains("\n");
    }

    private static InputStream stream(String body) {
        return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
    }

    private static JsonObject decision() {
        return JsonParser.parseString("""
                {"summary":"Safe test response.","decision":"Observe only.","message_intents":[],"research_queries":[],
                 "actions":[{"type":"observe","forward":0,"strafe":0,"ticks":0,"yawDelta":0,"pitchDelta":0,
                 "targetX":0,"targetY":0,"targetZ":0,"entityId":0,"sourceSlot":0,"targetSlot":0,"itemId":"","recipeId":""}]}
                """).getAsJsonObject();
    }

    private static String envelope(AIControlModelProtocol protocol, JsonObject decision) {
        JsonObject text = new JsonObject();
        text.addProperty("type", protocol == AIControlModelProtocol.RESPONSES ? "output_text" : "text");
        text.addProperty("text", decision.toString());
        JsonArray content = new JsonArray();
        content.add(text);
        JsonObject response = new JsonObject();
        if (protocol == AIControlModelProtocol.ANTHROPIC_MESSAGES) {
            response.add("content", content);
            response.addProperty("stop_reason", "end_turn");
        } else {
            JsonObject message = new JsonObject();
            message.addProperty("role", "assistant");
            if (protocol == AIControlModelProtocol.RESPONSES) {
                message.addProperty("type", "message");
                message.add("content", content);
                JsonArray output = new JsonArray();
                output.add(message);
                response.addProperty("status", "completed");
                response.add("output", output);
            } else {
                message.addProperty("content", decision.toString());
                JsonObject choice = new JsonObject();
                choice.add("message", message);
                JsonArray choices = new JsonArray();
                choices.add(choice);
                response.add("choices", choices);
            }
        }
        return response.toString();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }

    @FunctionalInterface
    private interface ResponseBody {
        InputStream read(HttpRequest request) throws IOException, InterruptedException;
    }

    /** All sends are handled in memory, including the optional research lookup. */
    private static final class FakeClient extends HttpClient {
        private final HttpClient defaults = HttpClient.newHttpClient();
        private final ResponseBody body;
        private final List<HttpRequest> requests = new ArrayList<>();
        private int status = 200;
        private String contentType = "application/json";

        private FakeClient(ResponseBody body) { this.body = body; }

        @Override
        @SuppressWarnings("unchecked")
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler)
                throws IOException, InterruptedException {
            requests.add(request);
            InputStream input = body.read(request);
            return (HttpResponse<T>) new HttpResponse<InputStream>() {
                @Override public int statusCode() { return status; }
                @Override public HttpRequest request() { return request; }
                @Override public Optional<HttpResponse<InputStream>> previousResponse() { return Optional.empty(); }
                @Override public HttpHeaders headers() { return HttpHeaders.of(Map.of("Content-Type", List.of(contentType)), (a, b) -> true); }
                @Override public InputStream body() { return input; }
                @Override public Optional<SSLSession> sslSession() { return Optional.empty(); }
                @Override public URI uri() { return request.uri(); }
                @Override public Version version() { return Version.HTTP_1_1; }
            };
        }

        @Override public Optional<CookieHandler> cookieHandler() { return defaults.cookieHandler(); }
        @Override public Optional<Duration> connectTimeout() { return defaults.connectTimeout(); }
        @Override public Redirect followRedirects() { return defaults.followRedirects(); }
        @Override public Optional<ProxySelector> proxy() { return defaults.proxy(); }
        @Override public SSLContext sslContext() { return defaults.sslContext(); }
        @Override public SSLParameters sslParameters() { return defaults.sslParameters(); }
        @Override public Optional<Authenticator> authenticator() { return defaults.authenticator(); }
        @Override public Version version() { return defaults.version(); }
        @Override public Optional<Executor> executor() { return defaults.executor(); }
        @Override public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
            try {
                return CompletableFuture.completedFuture(send(request, handler));
            } catch (IOException | InterruptedException failure) {
                return CompletableFuture.failedFuture(failure);
            }
        }
        @Override public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler,
                                                                         HttpResponse.PushPromiseHandler<T> pushPromiseHandler) {
            return sendAsync(request, handler);
        }
    }
}
