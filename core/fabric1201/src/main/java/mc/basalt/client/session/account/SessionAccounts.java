package mc.basalt.client.session.account;

import mc.basalt.client.session.SessionManager;
import mc.basalt.client.system.config.AccountVault;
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
    public static final String SOURCE_MICROSOFT = "microsoft";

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
                    && !SOURCE_SESSION.equals(source) && !SOURCE_MICROSOFT.equals(source)) {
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
            for (AccountVault.AccountMetadata metadata : AccountVault.get().metadata()) {
                if (launcher != null && (launcher.getProfileId().equals(metadata.id())
                        || launcher.getName().equalsIgnoreCase(metadata.name()))) continue;
                if (added.values().stream().anyMatch(account -> !SOURCE_MICROSOFT.equals(account.source)
                        && (account.id.equals(metadata.id()) || account.name.equalsIgnoreCase(metadata.name())))) continue;
                added.computeIfAbsent(metadata.id(), ignored -> new StoredAccount(metadata.id(), metadata.name(), SOURCE_MICROSOFT));
            }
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
                if (!SOURCE_MICROSOFT.equals(account.source)) return CompletableFuture.completedFuture(account.user);
                if (!AccountVault.get().isUnlocked()) return unavailable();
                AccountVault.Credential credential = AccountVault.get().credential(entry.id());
                if (credential == null) return unavailable();
                return MinecraftMicrosoftAuthenticator.refresh(credential.clientId(), credential.refreshToken())
                        .thenApply(this::installRefreshedMicrosoftIdentity);
            }
        }
        return unavailable();
    }

    public synchronized AccountEntry addOffline(String name) {
        captureLauncher();
        UUID id = SessionAccountPolicy.offlineId(name);
        StoredAccount account = new StoredAccount(new User(name, id.toString(), "0", Optional.empty(), Optional.empty(), User.Type.LEGACY), SOURCE_OFFLINE);
        putAdded(account);
        return account.entry();
    }

    /** Reuses a matching offline entry, or adds one for an AI player connection attempt. */
    public synchronized AccountEntry ensureOffline(String name) {
        entries();
        SessionAccountPolicy.username(name);
        StoredAccount named = added.values().stream().filter(account -> account.name.equalsIgnoreCase(name)).findFirst().orElse(null);
        if (named != null) {
            if (SOURCE_OFFLINE.equals(named.source)) return named.entry();
            throw SessionAccountPolicy.failure("该名称已属于其他账户，请在账户管理中选择对应账户。");
        }
        if (launcher != null && launcher.getName().equalsIgnoreCase(name)) {
            throw SessionAccountPolicy.failure("离线玩家名称与当前启动账户相同，请使用其他名称。");
        }
        return addOffline(name);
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
                StoredAccount account = new StoredAccount(new User(profile.name(), profile.id().toString(), validatedToken,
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
        StoredAccount account = added.get(id);
        if (account != null && SOURCE_MICROSOFT.equals(account.source)) AccountVault.get().remove(id);
        added.remove(id);
    }

    public synchronized boolean isRemovable(AccountEntry entry) {
        if (entry == null) return false;
        StoredAccount account = added.get(entry.id());
        return account != null && account.entry().equals(entry)
                && (!SOURCE_MICROSOFT.equals(account.source) || AccountVault.get().isUnlocked());
    }

    /** Installs the shared vault/OAuth workflow after the loader has initialized its account directory. */
    public static void installLoginProvider() {
        MicrosoftAccountLogin.install(new MicrosoftAccountLogin.Provider() {
            @Override public boolean vaultExists() { return AccountVault.get().exists(); }
            @Override public boolean vaultUnlocked() { return AccountVault.get().isUnlocked(); }
            @Override public String clientId() { return AccountVault.get().clientId(); }

            @Override public CompletableFuture<MicrosoftAccountLogin.Account> add(String clientId, char[] password) {
                final String validatedClient;
                try {
                    validatedClient = AccountVault.validateClientId(clientId);
                    AccountVault.get().setClientId(validatedClient);
                } catch (RuntimeException failure) {
                    java.util.Arrays.fill(password, '\0');
                    return CompletableFuture.failedFuture(failure);
                }
                CompletableFuture<Void> prepare;
                if (!AccountVault.get().exists()) {
                    prepare = CompletableFuture.runAsync(() -> {
                        try { AccountVault.get().create(validatedClient, password); }
                        finally { java.util.Arrays.fill(password, '\0'); }
                    });
                } else if (!AccountVault.get().isUnlocked()) {
                    prepare = CompletableFuture.runAsync(() -> {
                        try { AccountVault.get().unlock(password); }
                        finally { java.util.Arrays.fill(password, '\0'); }
                    });
                } else {
                    java.util.Arrays.fill(password, '\0');
                    prepare = CompletableFuture.completedFuture(null);
                }
                CompletableFuture<MinecraftMicrosoftAuthenticator.Identity> authorization = prepare
                        .thenCompose(ignored -> MinecraftMicrosoftAuthenticator.authorize(validatedClient));
                CompletableFuture<MicrosoftAccountLogin.Account> result = new CompletableFuture<>();
                authorization.whenComplete((identity, failure) -> {
                    if (failure != null) {
                        result.completeExceptionally(failure);
                        return;
                    }
                    Minecraft.getInstance().execute(() -> {
                        if (result.isCancelled()) return;
                        try {
                            AccountEntry entry = get().addMicrosoftIdentity(identity);
                            result.complete(new MicrosoftAccountLogin.Account(entry.id(), entry.name()));
                        } catch (RuntimeException rejected) {
                            result.completeExceptionally(rejected);
                        }
                    });
                });
                result.whenComplete((account, failure) -> {
                    if (result.isCancelled()) authorization.cancel(true);
                });
                return result;
            }

            @Override public CompletableFuture<Void> unlock(char[] password) {
                return CompletableFuture.runAsync(() -> {
                    try { AccountVault.get().unlock(password); }
                    finally { java.util.Arrays.fill(password, '\0'); }
                });
            }
        });
    }

    private synchronized AccountEntry addMicrosoftIdentity(MinecraftMicrosoftAuthenticator.Identity identity) {
        if (!AccountVault.get().isUnlocked()) throw SessionAccountPolicy.failure("请先解锁微软账号库。");
        User user = microsoftUser(identity);
        StoredAccount account = new StoredAccount(user, SOURCE_MICROSOFT);
        putAdded(account);
        try {
            AccountVault.get().add(identity.id(), identity.name(), identity.clientId(), identity.refreshToken());
        } catch (RuntimeException failure) {
            added.remove(identity.id(), account);
            throw failure;
        }
        return account.entry();
    }

    private synchronized User installRefreshedMicrosoftIdentity(MinecraftMicrosoftAuthenticator.Identity identity) {
        AccountVault.get().update(identity.id(), identity.name(), identity.clientId(), identity.refreshToken());
        User user = microsoftUser(identity);
        added.put(identity.id(), new StoredAccount(user, SOURCE_MICROSOFT));
        return user;
    }

    private static User microsoftUser(MinecraftMicrosoftAuthenticator.Identity identity) {
        return new User(identity.name(), identity.id().toString(), identity.minecraftAccessToken(), Optional.empty(),
                Optional.of(identity.clientId()), User.Type.MSA);
    }

    private void putAdded(StoredAccount account) {
        AccountEntry candidate = account.entry();
        if (launcher != null && (launcher.getProfileId().equals(candidate.id())
                || launcher.getName().equalsIgnoreCase(candidate.name()))) {
            throw SessionAccountPolicy.failure("该账户已在账户列表中。");
        }
        if (added.values().stream().anyMatch(existing -> existing.id.equals(candidate.id())
                || existing.name.equalsIgnoreCase(candidate.name()))) {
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
        return client == null || client.options == null || client.gui == null ? null : SessionManager.get().launcherUser();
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
        private final UUID id;
        private final String name;
        private final User user;
        private final String source;

        private StoredAccount(User user, String source) {
            this(user.getProfileId(), user.getName(), user, source);
        }

        private StoredAccount(UUID id, String name, String source) {
            this(id, name, null, source);
        }

        private StoredAccount(UUID id, String name, User user, String source) {
            this.id = id;
            this.name = name;
            this.user = user;
            this.source = source;
        }

        private AccountEntry entry() {
            return new AccountEntry(id, name, source, user != null || SOURCE_MICROSOFT.equals(source) && AccountVault.get().isUnlocked());
        }
    }
}
