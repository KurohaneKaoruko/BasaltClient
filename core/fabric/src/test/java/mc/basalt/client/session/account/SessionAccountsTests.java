package mc.basalt.client.session.account;

import net.minecraft.client.User;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import java.io.IOException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicReference;

/** Standalone JDK 21 checks: no game bootstrap, launcher, real credentials, or network access. */
public final class SessionAccountsTests {
    private static final UUID PROFILE_ID = UUID.fromString("8667ba71-b85a-4004-af54-457a9734eed7");
    private static final String FAKE_TOKEN = "not-a-real-credential.test.signature";
    private static final String PROFILE = "{\"id\":\"8667ba71b85a4004af54457a9734eed7\",\"name\":\"Test_User\",\"skins\":[],\"capes\":[]}";
    private static int checks;

    private SessionAccountsTests() {
    }

    public static void main(String[] args) throws Exception {
        validation();
        boundedBodies();
        localAccounts();
        importedSessions();
        System.out.println("Session account checks passed: " + checks);
    }

    private static void validation() {
        for (String name : List.of("abc", "Ab_", "0123456789ABCDEF")) {
            check(SessionAccountPolicy.username(name).equals(name), "Valid ASCII usernames remain unchanged");
        }
        for (String name : List.of("", "ab", "0123456789ABCDEFG", " test", "test ", "Test-User", "中文名", "abc\n", "ａｂｃ")) {
            rejects(() -> SessionAccountPolicy.username(name), "Invalid usernames are rejected");
        }
        rejects(() -> SessionAccountPolicy.username(null), "Null usernames are rejected");
        check(SessionAccountPolicy.offlineId("Notch").equals(UUID.fromString("b50ad385-829d-3141-a216-7e7d7539ba7f")), "OfflinePlayer UUID matches vanilla");
        check(!SessionAccountPolicy.offlineId("Notch").equals(SessionAccountPolicy.offlineId("notch")), "Offline UUIDs retain vanilla case sensitivity");
        check(SessionAccountPolicy.profileId("8667BA71B85A4004AF54457A9734EED7").equals(PROFILE_ID), "Compact UUIDs are validated and converted");
        check(SessionAccountPolicy.profileId(PROFILE_ID.toString()).equals(PROFILE_ID), "Canonical UUIDs are accepted");
        for (String id : List.of("1-1-1-1-1", "00000000000000000000000000000000", "8667ba71b85a4004af54457a9734eedZ", PROFILE_ID + " ")) {
            rejects(() -> SessionAccountPolicy.profileId(id), "Malformed and empty UUIDs are rejected");
        }
        check(SessionAccountPolicy.sessionToken(FAKE_TOKEN).equals(FAKE_TOKEN), "Opaque bearer credentials are not decoded");
        for (String token : List.of("", "Bearer " + FAKE_TOKEN, "abc\r\nAuthorization: secret", "abc def", "中文", "x".repeat(SessionAccountPolicy.MAX_TOKEN_CHARS + 1))) {
            rejects(() -> SessionAccountPolicy.sessionToken(token), "Invalid bearer input is rejected without echoing input");
        }
        SessionAccountPolicy.Profile profile = SessionAccountPolicy.profile(utf8(PROFILE));
        check(profile.id().equals(PROFILE_ID) && profile.name().equals("Test_User"), "Valid profiles contain only public identity");
        for (String invalid : List.of("[]", "{}", "null", "{id:'8667ba71b85a4004af54457a9734eed7',name:'Test_User'}",
                PROFILE + "{}", PROFILE.replace("Test_User", "not valid"), PROFILE.replace("\"Test_User\"", "123"),
                PROFILE.replace("\"skins\":[]", "\"name\":\"Other_User\""), PROFILE.replace("8667ba71b85a4004af54457a9734eed7", "1-1-1-1-1"))) {
            rejects(() -> SessionAccountPolicy.profile(utf8(invalid)), "Untrusted profile JSON is strictly validated");
        }
        rejects(() -> SessionAccountPolicy.profile(new byte[SessionAccountPolicy.MAX_PROFILE_BYTES + 1]), "Oversized parsed profiles are rejected");
        check(!SessionAccounts.errorMessage(new IllegalArgumentException(FAKE_TOKEN)).contains(FAKE_TOKEN), "Unexpected exception messages are never displayed");
        check(!SessionAccounts.errorMessage(new CompletionException(new IOException(FAKE_TOKEN))).contains(FAKE_TOKEN), "Nested remote causes are never displayed");
        check(SessionAccounts.AccountEntry.class.getRecordComponents().length == 4, "Public metadata has exactly four credential-free components");
    }

    private static void boundedBodies() {
        HttpResponse.BodySubscriber<byte[]> exact = SessionAccountPolicy.limitedBody();
        Subscription exactSubscription = new Subscription();
        exact.onSubscribe(exactSubscription);
        exact.onNext(List.of(ByteBuffer.allocate(SessionAccountPolicy.MAX_PROFILE_BYTES)));
        exact.onComplete();
        check(exact.getBody().toCompletableFuture().join().length == SessionAccountPolicy.MAX_PROFILE_BYTES, "The body limit is inclusive");
        check(!exactSubscription.cancelled, "A bounded response is not cancelled");

        HttpResponse.BodySubscriber<byte[]> overflow = SessionAccountPolicy.limitedBody();
        Subscription overflowSubscription = new Subscription();
        overflow.onSubscribe(overflowSubscription);
        overflow.onNext(List.of(ByteBuffer.allocate(SessionAccountPolicy.MAX_PROFILE_BYTES - 1)));
        overflow.onNext(List.of(ByteBuffer.allocate(2)));
        check(overflowSubscription.cancelled, "Cumulative streamed overflow cancels the subscription");
        futureFails(overflow.getBody().toCompletableFuture(), "Oversized bodies never reach parsing");

        HttpResponse.BodySubscriber<byte[]> batch = SessionAccountPolicy.limitedBody();
        Subscription batchSubscription = new Subscription();
        batch.onSubscribe(batchSubscription);
        batch.onNext(List.of(ByteBuffer.allocate(9000), ByteBuffer.allocate(9000)));
        check(batchSubscription.cancelled, "The entire buffer batch is counted before allocation");
        futureFails(batch.getBody().toCompletableFuture(), "Multi-buffer overflow is rejected");
        HttpResponse.BodySubscriber<byte[]> broken = SessionAccountPolicy.limitedBody();
        broken.onError(new IOException(FAKE_TOKEN));
        futureFails(broken.getBody().toCompletableFuture(), "Transport failures contain no raw cause");
    }

    private static void localAccounts() throws Exception {
        AtomicReference<User> current = new AtomicReference<>();
        SessionAccounts accounts = new SessionAccounts(current::get, null);
        check(accounts.entries().isEmpty(), "Launcher capture is deferred until a user is initialized");
        User launcher = user("Launch_User", PROFILE_ID, User.Type.MSA);
        current.set(launcher);
        SessionAccounts.AccountEntry launcherEntry = accounts.entries().getFirst();
        current.set(user("Other_User", UUID.randomUUID(), User.Type.MSA));
        check(accounts.authenticate(launcherEntry).join() == launcher, "Launcher is captured once, not after session swaps");
        check(!accounts.isRemovable(launcherEntry), "Launcher metadata is not removable");
        accounts.remove(launcherEntry.id());
        check(accounts.entries().contains(launcherEntry), "Removing a launcher UUID cannot delete the launcher");
        SessionAccounts.AccountEntry offline = accounts.addOffline("Offline_1");
        User offlineUser = accounts.authenticate(offline).join();
        check(offlineUser.getType() == User.Type.LEGACY, "Offline authentication returns a legacy User");
        check(offlineUser.getProfileId().equals(SessionAccountPolicy.offlineId("Offline_1")), "Offline identity uses the vanilla UUID");
        check(accounts.isRemovable(offline), "Local offline users can be removed");
        List<SessionAccounts.AccountEntry> snapshot = accounts.entries();
        rejectsUnsupported(() -> snapshot.clear());
        accounts.addOffline("Offline_2");
        check(snapshot.size() == 2, "Returned lists are snapshots, not mutable map views");
        rejects(() -> accounts.addOffline("Offline_1"), "A duplicate offline identity is rejected");
        check(accounts.entries().size() == 3, "A duplicate cannot replace or grow the account catalogue");
        accounts.remove(offline.id());
        futureFails(accounts.authenticate(offline), "Removed and forged local entries cannot authenticate");
        SessionAccounts.AccountEntry forged = new SessionAccounts.AccountEntry(launcherEntry.id(), launcherEntry.name(), SessionAccounts.SOURCE_SESSION, true);
        check(!accounts.isRemovable(forged), "A source-spoofed launcher is not removable");
        futureFails(accounts.authenticate(forged), "The source and UUID must both resolve to a stored account");

        SessionAccounts collisions = new SessionAccounts(() -> user("Different_User", offline.id(), User.Type.LEGACY), null);
        rejects(() -> collisions.addOffline("Offline_1"), "A launcher UUID collision is rejected rather than shadowed");
        check(collisions.entries().size() == 1 && !collisions.isRemovable(collisions.entries().getFirst()),
                "A UUID collision cannot make the launcher removable");

        SessionAccounts concurrent = new SessionAccounts(() -> null, null);
        for (int i = 0; i < 80; i++) {
            String name = "Concurrent_" + i;
            concurrent.addOffline(name);
            for (SessionAccounts.AccountEntry entry : concurrent.entries()) check(entry.id() != null, "Account snapshots remain safe after additions");
        }
        check(concurrent.entries().size() == 80, "Sequential additions retain every distinct entry");
    }

    private static void importedSessions() {
        TestHttp http = new TestHttp(200);
        SessionAccounts accounts = new SessionAccounts(() -> null, http);
        CompletableFuture<SessionAccounts.AccountEntry> imported = accounts.addSessionToken(FAKE_TOKEN);
        check(!imported.isDone(), "Import does not block waiting for the HTTP response");
        check(http.request.uri().equals(URI.create("https://api.minecraftservices.com/minecraft/profile")), "Credentials go only to the fixed Minecraft HTTPS endpoint");
        check(http.request.method().equals("GET"), "Profile validation is read-only");
        check(http.request.headers().firstValue("Authorization").orElseThrow().equals("Bearer " + FAKE_TOKEN), "Only a bearer authorization header carries the credential");
        check(http.request.timeout().orElseThrow().compareTo(Duration.ofSeconds(20)) == 0, "Every profile request has a finite timeout");
        http.body.complete(utf8(PROFILE));
        SessionAccounts.AccountEntry entry = imported.join();
        check(entry.source().equals(SessionAccounts.SOURCE_SESSION) && entry.canLogin(), "Imported metadata identifies its memory-only source");
        check(!entry.toString().contains(FAKE_TOKEN), "Public record toString never contains the imported credential");
        User user = accounts.authenticate(entry).join();
        check(user.getType() == User.Type.MSA && user.getAccessToken().equals(FAKE_TOKEN), "Imported authentication returns the correctly typed User");
        check(user.getXuid().isEmpty() && user.getClientId().isEmpty(), "Unknown Microsoft metadata is not fabricated");
        accounts.remove(entry.id());
        check(accounts.entries().isEmpty(), "Removing an imported account drops its local catalogue entry");
        futureFails(accounts.authenticate(entry), "A removed imported entry cannot retrieve its credential");

        for (int status : List.of(401, 403, 404, 429, 500, 302)) {
            TestHttp denied = new TestHttp(status);
            SessionAccounts rejected = new SessionAccounts(() -> null, denied);
            CompletableFuture<?> failure = rejected.addSessionToken(FAKE_TOKEN);
            denied.body.complete(utf8("untrusted response containing " + FAKE_TOKEN));
            futureFails(failure, "Non-200 status " + status + " is safely rejected");
            check(rejected.entries().isEmpty(), "Rejected sessions are never added");
        }
        TestHttp badProfile = new TestHttp(200);
        SessionAccounts rejected = new SessionAccounts(() -> null, badProfile);
        CompletableFuture<?> invalid = rejected.addSessionToken(FAKE_TOKEN);
        badProfile.body.complete(utf8(PROFILE.replace("Test_User", "invalid user")));
        futureFails(invalid, "An invalid profile cannot import an otherwise successful response");
        check(rejected.entries().isEmpty(), "Invalid profiles do not create accounts");
        TestHttp invalidInput = new TestHttp(200);
        futureFails(new SessionAccounts(() -> null, invalidInput).addSessionToken("Bearer " + FAKE_TOKEN), "Invalid token input returns a failed future");
        check(invalidInput.request == null, "Invalid credentials never issue a request");

        TestHttp transport = new TestHttp(200);
        CompletableFuture<?> transportFailure = new SessionAccounts(() -> null, transport).addSessionToken(FAKE_TOKEN);
        transport.body.completeExceptionally(new IOException(FAKE_TOKEN));
        futureFails(transportFailure, "Transport exceptions are replaced with a safe local message");
        TestHttp cancelled = new TestHttp(200);
        SessionAccounts cancelledAccounts = new SessionAccounts(() -> null, cancelled);
        CompletableFuture<?> pending = cancelledAccounts.addSessionToken(FAKE_TOKEN);
        pending.cancel(true);
        cancelled.body.complete(utf8(PROFILE));
        check(cancelled.network.isCancelled() && cancelledAccounts.entries().isEmpty(), "Cancelling an import cancels its request and prevents insertion");
    }

    private static User user(String name, UUID id, User.Type type) {
        return new User(name, id, FAKE_TOKEN, Optional.empty(), Optional.empty(), type);
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static void rejects(Runnable action, String message) {
        try {
            action.run();
            throw new AssertionError(message);
        } catch (SessionAccountPolicy.AccountException error) {
            check(error.getCause() == null && !error.toString().contains(FAKE_TOKEN), message);
        }
    }

    private static void rejectsUnsupported(Runnable action) {
        try {
            action.run();
            throw new AssertionError("Account snapshots must be immutable");
        } catch (UnsupportedOperationException expected) {
            checks++;
        }
    }

    private static Throwable failureOf(CompletableFuture<?> future) {
        try {
            future.join();
            throw new AssertionError("Expected an exceptional future");
        } catch (CompletionException error) {
            return error.getCause();
        }
    }

    private static void futureFails(CompletableFuture<?> future, String message) {
        Throwable failure = failureOf(future);
        check(failure instanceof SessionAccountPolicy.AccountException && failure.getCause() == null
                && !failure.toString().contains(FAKE_TOKEN) && !SessionAccounts.errorMessage(failure).contains(FAKE_TOKEN), message);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }

    private static final class Subscription implements Flow.Subscription {
        private boolean cancelled;

        @Override
        public void request(long n) {
        }

        @Override
        public void cancel() {
            cancelled = true;
        }
    }

    private static final class TestHttp extends HttpClient {
        private final int status;
        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private HttpRequest request;
        private CompletableFuture<?> network;

        private TestHttp(int status) { this.status = status; }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
            this.request = request;
            HttpResponse.ResponseInfo info = new HttpResponse.ResponseInfo() {
                public int statusCode() { return status; }
                public HttpHeaders headers() { return HttpHeaders.of(Map.of(), (name, value) -> true); }
                public Version version() { return Version.HTTP_1_1; }
            };
            CompletableFuture<HttpResponse<T>> result = body.thenCompose(bytes -> {
                HttpResponse.BodySubscriber<T> subscriber = handler.apply(info);
                subscriber.onSubscribe(new Subscription());
                subscriber.onNext(List.of(ByteBuffer.wrap(bytes)));
                subscriber.onComplete();
                return subscriber.getBody().toCompletableFuture().thenApply(value -> new TestResponse<>(status, request, value));
            });
            network = result;
            return result;
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler, HttpResponse.PushPromiseHandler<T> pushPromiseHandler) {
            return sendAsync(request, handler);
        }

        @Override
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) { throw new AssertionError("Synchronous HTTP is forbidden"); }
        public Optional<CookieHandler> cookieHandler() { return Optional.empty(); }
        public Optional<Duration> connectTimeout() { return Optional.of(Duration.ofSeconds(10)); }
        public Redirect followRedirects() { return Redirect.NEVER; }
        public Optional<ProxySelector> proxy() { return Optional.empty(); }
        public SSLContext sslContext() { throw new UnsupportedOperationException(); }
        public SSLParameters sslParameters() { return new SSLParameters(); }
        public Optional<Authenticator> authenticator() { return Optional.empty(); }
        public Version version() { return Version.HTTP_1_1; }
        public Optional<Executor> executor() { return Optional.empty(); }
    }

    private record TestResponse<T>(int statusCode, HttpRequest request, T body) implements HttpResponse<T> {
        public Optional<HttpResponse<T>> previousResponse() { return Optional.empty(); }
        public HttpHeaders headers() { return HttpHeaders.of(Map.of(), (name, value) -> true); }
        public Optional<SSLSession> sslSession() { return Optional.empty(); }
        public URI uri() { return request.uri(); }
        public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
    }
}
