package mc.basalt.client.session.account;

import mc.basalt.client.session.SessionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * In-process account catalogue. Callers receive Users and own session/profile-key installation.
 * No account or credential is written to disk. Imported tokens cannot be refreshed automatically.
 */
public final class SessionAccounts {
    public static final String SOURCE_LAUNCHER = "launcher";
    public static final String SOURCE_OFFLINE = "offline";
    public static final String SOURCE_SESSION = "session";

    private static final URI PROFILE_ENDPOINT = URI.create("https://api.minecraftservices.com/minecraft/profile");

    private final Map<UUID, StoredAccount> added = new LinkedHashMap<>();
    private final Supplier<User> launcherSupplier;
    private final HttpClient httpClient;
    private User launcher;

    private SessionAccounts() {
        this(SessionAccounts::initializedLauncher, null);
    }

    // Package-private injection keeps account policy checks independent of Minecraft/network initialization.
    SessionAccounts(Supplier<User> launcherSupplier, HttpClient httpClient) {
        this.launcherSupplier = Objects.requireNonNull(launcherSupplier);
        this.httpClient = httpClient;
    }

    private static final class Holder {
        private static final SessionAccounts INSTANCE = new SessionAccounts();
    }

    private static final class HttpHolder {
        private static final HttpClient CLIENT = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public static SessionAccounts get() {
        return Holder.INSTANCE;
    }

    /** Display-only metadata. */
    public record AccountEntry(UUID id, String name, String source, boolean canLogin) {
        public AccountEntry {
            Objects.requireNonNull(id, "id");
            SessionAccountPolicy.username(name);
            if (!SOURCE_LAUNCHER.equals(source) && !SOURCE_OFFLINE.equals(source)
                    && !SOURCE_SESSION.equals(source)) {
                throw SessionAccountPolicy.failure(SessionAccountPolicy.UNAVAILABLE);
            }
        }
    }

    /** Immutable snapshot; safe to iterate while another thread adds/removes local accounts. */
    public List<AccountEntry> entries() {
        List<AccountEntry> entries = new ArrayList<>();
        synchronized (this) {
            captureLauncher();
            if (launcher != null) entries.add(entry(launcher, SOURCE_LAUNCHER));
            for (StoredAccount account : added.values()) entries.add(account.entry());
        }
        return List.copyOf(entries);
    }

    public CompletableFuture<User> authenticate(AccountEntry entry) {
        if (entry == null) return unavailable();
        synchronized (this) {
            captureLauncher();
            if (SOURCE_LAUNCHER.equals(entry.source())) {
                if (launcher != null && entry(launcher, SOURCE_LAUNCHER).equals(entry)) {
                    return CompletableFuture.completedFuture(launcher);
                }
                return unavailable();
            }
            StoredAccount account = added.get(entry.id());
            if (account != null && account.entry().equals(entry)) {
                return CompletableFuture.completedFuture(account.user);
            }
        }
        return unavailable();
    }

    public synchronized AccountEntry addOffline(String name) {
        captureLauncher();
        UUID id = SessionAccountPolicy.offlineId(name);
        StoredAccount account = new StoredAccount(new User(name, id, "0", Optional.empty(), Optional.empty(), User.Type.LEGACY), SOURCE_OFFLINE);
        putAdded(account);
        return account.entry();
    }

    /** Validates a Minecraft-services bearer token asynchronously. Both token and User stay in memory. */
    public CompletableFuture<AccountEntry> addSessionToken(String token) {
        final String validatedToken;
        final CompletableFuture<HttpResponse<byte[]>> request;
        try {
            synchronized (this) {
                captureLauncher();
            }
            validatedToken = SessionAccountPolicy.sessionToken(token);
            HttpRequest profileRequest = HttpRequest.newBuilder(PROFILE_ENDPOINT)
                    .timeout(Duration.ofSeconds(20))
                    .header("Authorization", "Bearer " + validatedToken)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            request = (httpClient == null ? HttpHolder.CLIENT : httpClient)
                    .sendAsync(profileRequest, ignored -> SessionAccountPolicy.limitedBody());
        } catch (SessionAccountPolicy.AccountException error) {
            return CompletableFuture.failedFuture(error);
        } catch (RuntimeException ignored) {
            return CompletableFuture.failedFuture(SessionAccountPolicy.failure(SessionAccountPolicy.NETWORK_ERROR));
        }

        CompletableFuture<AccountEntry> result = new CompletableFuture<>();
        request.orTimeout(25, TimeUnit.SECONDS).whenComplete((response, error) -> {
            if (result.isDone()) return;
            if (error != null) {
                result.completeExceptionally(safeRequestFailure(error));
                return;
            }
            try {
                SessionAccountPolicy.requireSuccess(response.statusCode());
                SessionAccountPolicy.Profile profile = SessionAccountPolicy.profile(response.body());
                StoredAccount account = new StoredAccount(new User(profile.name(), profile.id(), validatedToken,
                        Optional.empty(), Optional.empty(), User.Type.MSA), SOURCE_SESSION);
                synchronized (this) {
                    if (result.isDone()) return;
                    putAdded(account);
                    if (!result.complete(account.entry())) added.remove(profile.id(), account);
                }
            } catch (SessionAccountPolicy.AccountException failure) {
                result.completeExceptionally(failure);
            } catch (RuntimeException ignored) {
                result.completeExceptionally(SessionAccountPolicy.failure(SessionAccountPolicy.INVALID_PROFILE));
            }
        });
        result.whenComplete((entry, error) -> {
            if (result.isCancelled()) request.cancel(true);
        });
        return result;
    }

    /** Removes only a locally added entry; the launcher identity is never removable. */
    public synchronized void remove(UUID id) {
        added.remove(id);
    }

    public synchronized boolean isRemovable(AccountEntry entry) {
        if (entry == null) return false;
        StoredAccount account = added.get(entry.id());
        return account != null && account.entry().equals(entry);
    }

    private void putAdded(StoredAccount account) {
        AccountEntry candidate = account.entry();
        if (launcher != null && (launcher.getProfileId().equals(candidate.id())
                || launcher.getName().equalsIgnoreCase(candidate.name()))) {
            throw SessionAccountPolicy.failure("该账户已在账户列表中。");
        }
        if (added.values().stream().anyMatch(existing -> existing.user.getProfileId().equals(candidate.id())
                || existing.user.getName().equalsIgnoreCase(candidate.name()))) {
            throw SessionAccountPolicy.failure("该账户已在账户列表中。");
        }
        added.put(candidate.id(), account);
    }

    /** Safe for a UI label: never returns arbitrary exception messages or remote response content. */
    public static String errorMessage(Throwable error) {
        for (int depth = 0; depth < 8 && (error instanceof CompletionException || error instanceof ExecutionException); depth++) {
            error = error.getCause();
        }
        if (error instanceof SessionAccountPolicy.AccountException) return error.getMessage();
        if (error instanceof java.util.concurrent.CancellationException) return "账户登录已取消。";
        return "账户登录失败，请检查网络或重新添加账户后重试。";
    }

    private static User initializedLauncher() {
        Minecraft client = Minecraft.getInstance();
        return client == null || !client.isGameLoadFinished() ? null : SessionManager.get().launcherUser();
    }

    private void captureLauncher() {
        if (launcher == null) launcher = launcherSupplier.get();
    }

    private static AccountEntry entry(User user, String source) {
        return new AccountEntry(user.getProfileId(), user.getName(), source, true);
    }

    private static CompletableFuture<User> unavailable() {
        return CompletableFuture.failedFuture(SessionAccountPolicy.failure(SessionAccountPolicy.UNAVAILABLE));
    }

    private static SessionAccountPolicy.AccountException safeRequestFailure(Throwable error) {
        for (int depth = 0; depth < 8 && (error instanceof CompletionException || error instanceof ExecutionException); depth++) {
            error = error.getCause();
        }
        if (error instanceof SessionAccountPolicy.AccountException accountError) {
            return SessionAccountPolicy.failure(accountError.getMessage());
        }
        return SessionAccountPolicy.failure(SessionAccountPolicy.NETWORK_ERROR);
    }

    /** Deliberately not a record: no generated credential-bearing toString(). */
    private static final class StoredAccount {
        private final User user;
        private final String source;

        private StoredAccount(User user, String source) {
            this.user = user;
            this.source = source;
        }

        private AccountEntry entry() {
            return SessionAccounts.entry(user, source);
        }
    }
}
