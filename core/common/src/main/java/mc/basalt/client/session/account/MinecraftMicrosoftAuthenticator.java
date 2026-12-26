package mc.basalt.client.session.account;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import mc.basalt.client.system.config.AccountVault;
import net.minecraft.Util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;

/** Browser-based Microsoft OAuth, Xbox Live exchange, and Minecraft profile validation. */
public final class MinecraftMicrosoftAuthenticator {
    private static final URI AUTHORIZE = URI.create("https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize");
    private static final URI TOKEN = URI.create("https://login.microsoftonline.com/consumers/oauth2/v2.0/token");
    private static final URI XBL_AUTH = URI.create("https://user.auth.xboxlive.com/user/authenticate");
    private static final URI XSTS_AUTH = URI.create("https://xsts.auth.xboxlive.com/xsts/authorize");
    private static final URI MINECRAFT_LOGIN = URI.create("https://api.minecraftservices.com/authentication/login_with_xbox");
    private static final URI PROFILE = URI.create("https://api.minecraftservices.com/minecraft/profile");
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private static final SecureRandom RANDOM = new SecureRandom();

    private MinecraftMicrosoftAuthenticator() { }

    /** Contains only the Minecraft identity and the OAuth refresh credential; never logs or serializes it. */
    public static final class Identity {
        private final UUID id;
        private final String name;
        private final String minecraftAccessToken;
        private final String refreshToken;
        private final String clientId;

        private Identity(UUID id, String name, String minecraftAccessToken, String refreshToken, String clientId) {
            this.id = id;
            this.name = name;
            this.minecraftAccessToken = minecraftAccessToken;
            this.refreshToken = refreshToken;
            this.clientId = clientId;
        }

        public UUID id() { return id; }
        public String name() { return name; }
        public String minecraftAccessToken() { return minecraftAccessToken; }
        public String refreshToken() { return refreshToken; }
        public String clientId() { return clientId; }
        @Override public String toString() { return "Identity[id=" + id + ", name=" + name + ", tokens=<redacted>]"; }
    }

    /** Starts an authorization-code flow in the system browser and waits on a loopback callback. */
    public static CompletableFuture<Identity> authorize(String clientId) {
        final String validatedClientId;
        final HttpServer server;
        final String redirect;
        final String state;
        final String verifier;
        final CompletableFuture<String> code = new CompletableFuture<>();
        HttpServer listeningServer = null;
        try {
            validatedClientId = AccountVault.validateClientId(clientId);
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            listeningServer = server;
            server.setExecutor(command -> {
                Thread thread = new Thread(command, "Basalt-Microsoft-OAuth-Callback");
                thread.setDaemon(true);
                thread.start();
            });
            redirect = "http://localhost:" + server.getAddress().getPort();
            state = randomUrlToken(32);
            verifier = randomUrlToken(48);
            server.createContext("/", exchange -> callback(exchange, state, code));
            server.start();
            URI url = authorizationUri(validatedClientId, redirect, state, verifier);
            try {
                Util.getPlatform().openUri(url.toString());
            } catch (RuntimeException unavailable) {
                throw new IllegalStateException("无法打开系统浏览器；请检查默认浏览器设置后重试。", unavailable);
            }
        } catch (Throwable failure) {
            if (listeningServer != null) listeningServer.stop(0);
            return CompletableFuture.failedFuture(safeFailure(failure));
        }

        CompletableFuture<Identity> result = code.orTimeout(5, TimeUnit.MINUTES)
                .thenCompose(authCode -> exchangeAuthorizationCode(validatedClientId, redirect, authCode, verifier))
                .thenCompose(tokens -> minecraftIdentity(validatedClientId, tokens.access, tokens.refresh));
        result.whenComplete((identity, failure) -> {
            if (result.isCancelled()) code.completeExceptionally(new java.util.concurrent.CancellationException());
            try { server.stop(0); } catch (RuntimeException ignored) { }
        });
        return result;
    }

    /** Renews an existing account using its refresh token and verifies the resulting Minecraft profile. */
    public static CompletableFuture<Identity> refresh(String clientId, String refreshToken) {
        final String validatedClientId;
        try {
            validatedClientId = AccountVault.validateClientId(clientId);
            if (refreshToken == null || refreshToken.isBlank() || refreshToken.length() > 16_384) {
                throw new IllegalArgumentException("微软账号续期凭据无效，请重新授权该账号。");
            }
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(safeFailure(failure));
        }
        return postForm(TOKEN, form(Map.of("client_id", validatedClientId, "refresh_token", refreshToken,
                        "grant_type", "refresh_token", "scope", "XboxLive.signin offline_access")))
                .thenCompose(response -> tokens(response, refreshToken))
                .thenCompose(tokens -> minecraftIdentity(validatedClientId, tokens.access, tokens.refresh));
    }

    private static URI authorizationUri(String clientId, String redirect, String state, String verifier) {
        String challenge;
        try {
            challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("Secure Microsoft authorization is unavailable.");
        }
        String query = form(Map.of("client_id", clientId, "response_type", "code", "response_mode", "query",
                "scope", "XboxLive.signin offline_access", "redirect_uri", redirect,
                "prompt", "select_account", "state", state, "code_challenge", challenge,
                "code_challenge_method", "S256"));
        return URI.create(AUTHORIZE + "?" + query);
    }

    private static void callback(HttpExchange exchange, String expectedState, CompletableFuture<String> code) {
        try (exchange) {
            if (!exchange.getRemoteAddress().getAddress().isLoopbackAddress()) {
                respond(exchange, 403, "This local sign-in callback only accepts connections from this device.");
                return;
            }
            if (!"GET".equals(exchange.getRequestMethod())) {
                respond(exchange, 405, "Use the browser sign-in page.");
                return;
            }
            String query = exchange.getRequestURI().getRawQuery();
            if (query == null || query.length() > 8_192) {
                respond(exchange, 400, "The sign-in response was invalid. Return to Minecraft and try again.");
                return;
            }
            Map<String, String> values = parseQuery(query);
            String receivedState = values.get("state");
            if (receivedState == null || !MessageDigest.isEqual(expectedState.getBytes(StandardCharsets.UTF_8),
                    receivedState.getBytes(StandardCharsets.UTF_8))) {
                code.completeExceptionally(new IllegalStateException("Microsoft sign-in response did not match this request."));
                respond(exchange, 400, "The sign-in response did not match this request. Return to Minecraft and retry.");
                return;
            }
            if (values.containsKey("error")) {
                code.completeExceptionally(new IllegalStateException("Microsoft sign-in was cancelled or declined."));
                respond(exchange, 200, "Sign-in was cancelled. You can close this tab and return to Minecraft.");
                return;
            }
            String authCode = values.get("code");
            if (authCode == null || authCode.isBlank() || authCode.length() > 8_192) {
                code.completeExceptionally(new IllegalStateException("Microsoft sign-in response did not match this request."));
                respond(exchange, 400, "The sign-in response did not match this request. Return to Minecraft and retry.");
                return;
            }
            code.complete(authCode);
            respond(exchange, 200, "Microsoft sign-in received. You can close this tab and return to Minecraft.");
        } catch (Exception ignored) {
            code.completeExceptionally(new IllegalStateException("Unable to receive the Microsoft sign-in response."));
        }
    }

    private static void respond(HttpExchange exchange, int status, String message) throws IOException {
        byte[] body = ("<!doctype html><meta charset=utf-8><title>Basalt</title><p>" + message + "</p>")
                .getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String pair : query.split("&")) {
            int equals = pair.indexOf('=');
            String key = URLDecoder.decode(equals < 0 ? pair : pair.substring(0, equals), StandardCharsets.UTF_8);
            String value = URLDecoder.decode(equals < 0 ? "" : pair.substring(equals + 1), StandardCharsets.UTF_8);
            if (result.putIfAbsent(key, value) != null) throw new IllegalArgumentException("Duplicate OAuth parameter");
        }
        return result;
    }

    private static CompletableFuture<Tokens> exchangeAuthorizationCode(String clientId, String redirect, String code, String verifier) {
        return postForm(TOKEN, form(Map.of("client_id", clientId, "code", code, "grant_type", "authorization_code",
                        "redirect_uri", redirect, "scope", "XboxLive.signin offline_access",
                        "code_verifier", verifier)))
                .thenCompose(response -> tokens(response, ""));
    }

    private static CompletableFuture<Tokens> tokens(HttpResponse<byte[]> response, String previousRefresh) {
        if (response.statusCode() != 200) return CompletableFuture.failedFuture(oauthStatus(response.statusCode()));
        try {
            JsonObject json = json(response.body());
            String access = string(json, "access_token", 16_384);
            String refresh = json.has("refresh_token") ? string(json, "refresh_token", 16_384) : previousRefresh;
            if (refresh.isBlank()) throw new IllegalArgumentException();
            return CompletableFuture.completedFuture(new Tokens(access, refresh));
        } catch (RuntimeException ignored) {
            return CompletableFuture.failedFuture(new IllegalStateException("Microsoft did not return usable account tokens."));
        }
    }

    private static CompletableFuture<Identity> minecraftIdentity(String clientId, String msaAccess, String refresh) {
        JsonObject userRequest = new JsonObject();
        JsonObject properties = new JsonObject();
        properties.addProperty("AuthMethod", "RPS");
        properties.addProperty("SiteName", "user.auth.xboxlive.com");
        properties.addProperty("RpsTicket", "d=" + msaAccess);
        userRequest.add("Properties", properties);
        userRequest.addProperty("RelyingParty", "http://auth.xboxlive.com");
        userRequest.addProperty("TokenType", "JWT");
        return postJson(XBL_AUTH, userRequest).thenCompose(response -> {
            if (response.statusCode() != 200) return CompletableFuture.failedFuture(safeHttpFailure("xboxUser", response.statusCode()));
            JsonObject body;
            try { body = json(response.body()); }
            catch (RuntimeException ignored) { return CompletableFuture.failedFuture(new IllegalStateException("Xbox Live returned an invalid response.")); }
            String xbl = string(body, "Token", 16_384);
            String hash = string(body.getAsJsonObject("DisplayClaims").getAsJsonArray("xui").get(0).getAsJsonObject(), "uhs", 256);

            JsonObject xstsRequest = new JsonObject();
            JsonObject xstsProperties = new JsonObject();
            JsonArray userTokens = new JsonArray(); userTokens.add(xbl);
            xstsProperties.add("UserTokens", userTokens);
            xstsProperties.addProperty("SandboxId", "RETAIL");
            xstsRequest.add("Properties", xstsProperties);
            xstsRequest.addProperty("RelyingParty", "rp://api.minecraftservices.com/");
            xstsRequest.addProperty("TokenType", "JWT");
            return postJson(XSTS_AUTH, xstsRequest).thenCompose(xstsResponse -> {
                if (xstsResponse.statusCode() != 200) return CompletableFuture.failedFuture(xstsFailure(xstsResponse));
                JsonObject xsts;
                try { xsts = json(xstsResponse.body()); }
                catch (RuntimeException ignored) { return CompletableFuture.failedFuture(new IllegalStateException("Xbox security validation returned an invalid response.")); }
                String xstsToken = string(xsts, "Token", 16_384);
                String xstsHash = string(xsts.getAsJsonObject("DisplayClaims").getAsJsonArray("xui").get(0).getAsJsonObject(), "uhs", 256);
                if (!hash.equals(xstsHash)) return CompletableFuture.failedFuture(new IllegalStateException("Xbox account identity validation failed."));

                JsonObject minecraftRequest = new JsonObject();
                minecraftRequest.addProperty("identityToken", "XBL3.0 x=" + hash + ";" + xstsToken);
                return postJson(MINECRAFT_LOGIN, minecraftRequest).thenCompose(loginResponse -> {
                    if (loginResponse.statusCode() != 200) return CompletableFuture.failedFuture(safeHttpFailure("minecraftLogin", loginResponse.statusCode()));
                    String minecraftAccess;
                    try { minecraftAccess = string(json(loginResponse.body()), "access_token", 16_384); }
                    catch (RuntimeException ignored) { return CompletableFuture.failedFuture(new IllegalStateException("Minecraft Services returned an invalid session.")); }
                    HttpRequest profileRequest = HttpRequest.newBuilder(PROFILE).timeout(REQUEST_TIMEOUT)
                            .header("Authorization", "Bearer " + minecraftAccess).header("Accept", "application/json").GET().build();
                    return HTTP.sendAsync(profileRequest, limitedBody()).thenApply(profileResponse -> {
                        if (profileResponse.statusCode() != 200) throw safeHttpFailure("profile", profileResponse.statusCode());
                        JsonObject profile = json(profileResponse.body());
                        String name = string(profile, "name", 16);
                        if (!name.matches("[A-Za-z0-9_]{3,16}")) throw new IllegalStateException("Minecraft Java profile name is invalid.");
                        UUID id = UUID.fromString(formatUuid(string(profile, "id", 36)));
                        if (id.getMostSignificantBits() == 0 && id.getLeastSignificantBits() == 0) throw new IllegalStateException("Minecraft profile identity is invalid.");
                        return new Identity(id, name, minecraftAccess, refresh, clientId);
                    });
                });
            });
        }).exceptionallyCompose(failure -> CompletableFuture.failedFuture(safeFailure(failure)));
    }

    private static CompletableFuture<HttpResponse<byte[]>> postJson(URI endpoint, JsonObject payload) {
        HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8)).build();
        return send(request);
    }

    private static CompletableFuture<HttpResponse<byte[]>> postForm(URI endpoint, String payload) {
        HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json").header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8)).build();
        return send(request);
    }

    private static CompletableFuture<HttpResponse<byte[]>> send(HttpRequest request) {
        return HTTP.sendAsync(request, limitedBody()).exceptionallyCompose(ignored ->
                CompletableFuture.failedFuture(new IllegalStateException("无法连接 Microsoft、Xbox Live 或 Minecraft Services，请检查网络后重试。")));
    }

    private static HttpResponse.BodyHandler<byte[]> limitedBody() {
        return ignored -> new HttpResponse.BodySubscriber<>() {
            private final CompletableFuture<byte[]> body = new CompletableFuture<>();
            private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            private Flow.Subscription subscription;
            @Override public java.util.concurrent.CompletionStage<byte[]> getBody() { return body; }
            @Override public void onSubscribe(Flow.Subscription value) { subscription = value; value.request(1); }
            @Override public void onNext(List<ByteBuffer> buffers) {
                long total = bytes.size();
                for (ByteBuffer buffer : buffers) total += buffer.remaining();
                if (total > MAX_RESPONSE_BYTES) { subscription.cancel(); body.completeExceptionally(new IllegalStateException("Authentication response exceeds size limit.")); return; }
                for (ByteBuffer buffer : buffers) { byte[] chunk = new byte[buffer.remaining()]; buffer.get(chunk); bytes.writeBytes(chunk); }
                subscription.request(1);
            }
            @Override public void onError(Throwable failure) { body.completeExceptionally(failure); }
            @Override public void onComplete() { body.complete(bytes.toByteArray()); }
        };
    }

    private static String form(Map<String, String> values) {
        return values.entrySet().stream().map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
                .collect(java.util.stream.Collectors.joining("&"));
    }

    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }

    private static String randomUrlToken(int bytes) {
        byte[] value = new byte[bytes]; RANDOM.nextBytes(value);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }

    private static JsonObject json(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_RESPONSE_BYTES) throw new IllegalArgumentException();
        JsonElement root = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
        if (!root.isJsonObject()) throw new IllegalArgumentException();
        return root.getAsJsonObject();
    }

    private static String string(JsonObject object, String key, int max) {
        JsonElement value = object == null ? null : object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) throw new IllegalArgumentException();
        String result = value.getAsString();
        if (result.isBlank() || result.length() > max || result.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException();
        return result;
    }

    private static String formatUuid(String id) {
        if (id.matches("[0-9a-fA-F]{32}")) return id.substring(0,8)+"-"+id.substring(8,12)+"-"+id.substring(12,16)+"-"+id.substring(16,20)+"-"+id.substring(20);
        if (id.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) return id;
        throw new IllegalArgumentException();
    }

    private static IllegalStateException oauthStatus(int status) {
        return new IllegalStateException(status == 400 || status == 401
                ? "Microsoft OAuth rejected the authorization code or Client ID. Check the app registration and redirect URI."
                : "Microsoft OAuth could not complete the sign-in. Try again later.");
    }

    private static IllegalStateException xstsFailure(HttpResponse<byte[]> response) {
        try {
            JsonObject body = json(response.body());
            long code = body.get("XErr").getAsLong();
            if (code == 2148916233L) return new IllegalStateException("This Microsoft account does not have an Xbox profile.");
            if (code == 2148916235L) return new IllegalStateException("Xbox services are not available for this account.");
            if (code == 2148916236L || code == 2148916237L || code == 2148916238L) return new IllegalStateException("Xbox account age or family settings prevent sign-in.");
        } catch (RuntimeException ignored) { }
        return new IllegalStateException("Xbox Live could not authorize this account for Minecraft.");
    }

    private static IllegalStateException safeHttpFailure(String endpoint, int status) {
        if (endpoint.equals("profile") && status == 404) return new IllegalStateException("This account has no Minecraft Java Edition profile.");
        if (endpoint.equals("minecraftLogin") && (status == 401 || status == 403)) return new IllegalStateException("Minecraft Services rejected this Xbox session.");
        return new IllegalStateException("Microsoft account authentication failed at " + endpoint + " (HTTP " + status + ").");
    }

    private static RuntimeException safeFailure(Throwable failure) {
        while ((failure instanceof CompletionException || failure instanceof java.util.concurrent.ExecutionException) && failure.getCause() != null) failure = failure.getCause();
        if (failure instanceof RuntimeException runtime && runtime.getMessage() != null
                && !runtime.getMessage().contains("Bearer") && !runtime.getMessage().contains("refresh_token")) return runtime;
        return new IllegalStateException("Microsoft sign-in failed. No token details were retained in the error.");
    }

    private record Tokens(String access, String refresh) { }
}
