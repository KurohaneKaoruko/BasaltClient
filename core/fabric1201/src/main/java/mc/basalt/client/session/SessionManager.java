/* SPDX-License-Identifier: GPL-3.0-only
 * Same-JVM session-context design adapted from Tandem by releaseofliability
 * (GPL-3.0). Ported to Fabric Minecraft 1.20.1 / Mojang mappings.
 */
package mc.basalt.client.session;

import com.mojang.logging.LogUtils;
import mc.basalt.client.gui.IndependentUiScreen;
import mc.basalt.client.mixin.session.ClientSessionAccess;
import mc.basalt.client.mixin.session.CommonSessionAccess;
import mc.basalt.client.mixin.session.CustomPayloadSessionAccess;
import mc.basalt.client.mixin.session.DownloadedPacksSessionAccess;
import mc.basalt.client.mixin.session.HandshakeSessionAccess;
import mc.basalt.client.mixin.session.FabricNetworkingSessionAccess;
import mc.basalt.client.mixin.session.MinecraftSessionAccess;
import mc.basalt.client.system.modules.ai.AIAccounts;
import mc.basalt.client.system.modules.ai.AIActor;
import mc.basalt.client.system.modules.ai.AIPlayer;
import mc.basalt.client.session.account.SessionAccounts;
import mc.basalt.client.system.modules.ai.FabricAIActor;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerNameResolver;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundResourcePackPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateTagsPacket;
import net.minecraft.network.protocol.game.ServerboundResourcePackPacket;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.login.ClientboundCustomQueryPacket;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import org.slf4j.Logger;

import java.net.IDN;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;

/**
 * Owns at most three independent multiplayer clients in this Minecraft process.
 * All Minecraft context mutation is confined to the render/client thread. Netty
 * only reads the concurrent connection index and queues work onto that thread.
 */
public final class SessionManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final SessionManager INSTANCE = new SessionManager();
    private static final int MAX_SESSIONS = 3;
    private static final long CONNECT_TIMEOUT = TimeUnit.SECONDS.toNanos(45);

    public record SessionView(UUID id, String name, String state, boolean active, boolean ready) {}

    private final List<ClientSession> clients = new ArrayList<>();
    private final Map<Connection, ClientSession> connections = new ConcurrentHashMap<>();
    // Late packets must remain inert after a connection leaves the live index.
    // Weak keys avoid retaining disconnected channels for the entire game process.
    private final Set<Connection> retired = Collections.newSetFromMap(Collections.synchronizedMap(new WeakHashMap<>()));
    private final ConcurrentLinkedQueue<ClientSession> disconnects = new ConcurrentLinkedQueue<>();
    private final ThreadLocal<ClientSession> context = new ThreadLocal<>();
    private final SessionCompatibility compatibility = new SessionCompatibility();
    private volatile ClientSession active;
    private volatile List<SessionView> views = List.of();
    private volatile String status = "Join a multiplayer server to start a session.";
    private SessionIdentity launcherIdentity;
    private SessionRenderContext launcherRender;
    private Gui launcherGui;
    private boolean initialized;
    private boolean closing;
    private boolean ticking;

    private SessionManager() {}

    public static SessionManager get() {
        return INSTANCE;
    }

    public void initialize() {
        if (initialized) return;
        // Mod construction precedes the completed client. Capture launcher state on its first tick.
        SessionIsolation.install(this::isBackgroundContext, this::isForegroundConnection);
        AIAccounts.install(new SessionAccountProvider(this));
        SessionAccounts.installLoginProvider();
        initialized = true;
    }

    private void initializeClient() {
        requireClientThread();
        if (launcherIdentity != null) return;
        Minecraft mc = Minecraft.getInstance();
        launcherIdentity = SessionIdentity.capture(mc);
        launcherRender = SessionRenderContext.current(mc);
        launcherGui = mc.gui;
    }

    public List<SessionView> sessions() {
        return views;
    }

    public List<AIAccounts.Entry> aiAccounts() {
        requireClientThread(); initializeClient(); trackCurrent();
        return clients.stream().map(session -> new AIAccounts.Entry(session.identity.user.getProfileId(), session.identity.user.getName(), session == active, session.ready())).toList();
    }

    public List<AIAccounts.ManagedEntry> managedAiAccounts() {
        requireClientThread(); initializeClient(); trackCurrent();
        Minecraft minecraft = Minecraft.getInstance();
        return SessionAccounts.get().entries().stream().map(entry -> {
            ClientSession connected = clients.stream()
                    .filter(session -> session.identity.user.getProfileId().equals(entry.id())).findFirst().orElse(null);
            boolean ready = connected != null && connected.ready();
            boolean canConnect = connected == null && entry.canLogin() && !closing && !minecraft.hasSingleplayerServer()
                    && currentServer() != null && clients.size() < MAX_SESSIONS && canConnect();
            String connectionHint = !entry.canLogin() ? "账号暂不可登录。"
                    : minecraft.hasSingleplayerServer() ? "单人世界使用本地 AI 玩家。"
                    : currentServer() == null ? "请先正常加入多人服务器。"
                    : clients.size() >= MAX_SESSIONS ? "额外账号连接已达上限。"
                    : canConnect ? "可连接到当前服务器。"
                    : status.isBlank() ? "当前服务器不支持额外账号连接。" : status;
            return new AIAccounts.ManagedEntry(entry.id(), entry.name(), entry.source(), entry.canLogin(),
                    SessionAccounts.get().isRemovable(entry) && !launcherIdentity.user.getProfileId().equals(entry.id()),
                    connected != null, ready,
                    connected != null && connected == active, AIAccounts.controlled(entry.id()), canConnect, connectionHint);
        }).toList();
    }

    boolean activateConnectedAccount(UUID account) {
        requireClientThread(); initializeClient(); trackCurrent();
        for (ClientSession session : clients) {
            if (!account.equals(session.identity.user.getProfileId())) continue;
            activate(session.id);
            return true;
        }
        return false;
    }

    public AIActor attachAI(UUID account, double radius) {
        requireClientThread(); initializeClient(); trackCurrent();
        ClientSession session = clients.stream().filter(client -> client.identity.user.getProfileId().equals(account)).findFirst()
                .orElseThrow(() -> new IllegalStateException("该账号尚未连接服务器。"));
        if (session.aiActor != null && session.aiActor.connected()) throw new IllegalStateException("这个账号已由其他 AI 会话操控。");
        FabricAIActor result = new FabricAIActor(new FabricAIActor.Context() {
            @Override public boolean ready() { return session.ready(); }
            @Override public boolean foreground() { return session == active; }
            @Override public net.minecraft.client.player.LocalPlayer player() { return session.player; }
            @Override public ClientLevel level() { return session.level; }
            @Override public net.minecraft.client.multiplayer.MultiPlayerGameMode gameMode() { return session.gameMode; }
            @Override public void run(Runnable action) { inSession(session, action); }
        }, account, session.identity.user.getName(), radius);
        session.aiActor = result; return result;
    }

    public String status() {
        return status;
    }

    /** The original launcher identity, captured before any managed session can be installed. */
    public User launcherUser() {
        requireClientThread();
        initializeClient();
        return launcherIdentity.user;
    }

    public boolean canSwitchLauncherAccount() {
        Minecraft mc = Minecraft.getInstance();
        return mc.isSameThread() && !closing && clients.isEmpty() && mc.level == null
                && mc.getSingleplayerServer() == null && ((MinecraftSessionAccess) mc).basalt$sessionsPending() == null;
    }

    /** Installs an account as the vanilla identity before joining a world, without retaining a credential on disk. */
    public void switchLauncherAccount(User user) {
        requireClientThread(); initializeClient();
        Objects.requireNonNull(user, "user");
        if (!canSwitchLauncherAccount()) throw reject("Return to the title or server list and close all connected sessions before switching the launch account.");
        Minecraft mc = Minecraft.getInstance();
        SessionIdentity replacement;
        try {
            replacement = SessionIdentity.create(mc, user, "");
        } catch (RuntimeException failure) {
            throw reject("Could not initialize this account for a normal Minecraft login.");
        }
        SessionIdentity previous = launcherIdentity;
        replacement.bind(mc);
        launcherIdentity = replacement;
        previous.close();
        status = "Launch account set to " + user.getName() + ".";
        publish();
    }

    public ServerData currentServer() {
        ClientSession foreground = active;
        return foreground == null ? null : foreground.server;
    }

    public boolean canConnect() {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread() || closing || mc.getSingleplayerServer() != null || clients.size() >= MAX_SESSIONS) return false;
        if (clients.stream().anyMatch(session -> session.joinCompletion != null)) return false;
        if (active != null && (compatibility.hasServerPacks(active.connection) || hasServerPacks(mc))) {
            status = "Additional accounts currently require a server without server resource packs.";
            return false;
        }
        if (mc.getOverlay() != null) return false;
        return active == null ? ((MinecraftSessionAccess) mc).basalt$sessionsPending() == null : active.ready();
    }

    /** Loader registry IDs are process-global, even when their packets belong to another account. */
    public boolean sharesRegistries() {
        return connections.size() > 1 || compatibility.admitting();
    }

    public void rejectRegistrySync(Connection connection) {
        ClientSession session = connections.get(connection);
        String reason = "This account requires different shared registry mappings. Close the other sessions before joining it.";
        if (session != null) requestClose(session, reason);
        connection.disconnect(Component.literal(reason));
    }

    public boolean isBackgroundContext() {
        ClientSession bound = context.get();
        return bound != null && bound != active;
    }

    /** Safe from Netty: deliberately compares against the stable foreground, never mc.player. */
    public boolean isForegroundConnection(Connection connection) {
        ClientSession foreground = active;
        if (connection == null) return foreground == null && !isBackgroundContext();
        if (retired.contains(connection)) return false;
        return foreground == null ? !connections.containsKey(connection) : foreground.connection == connection;
    }

    public void connect(User user, ServerData server) {
        join(user, server, true, new CompletableFuture<>());
    }

    public void connectForAI(User user, ServerData server) {
        join(user, server, false, new CompletableFuture<>());
    }

    void join(User user, ServerData server, boolean manual, CompletableFuture<UUID> completion) {
        requireClientThread();
        initialize();
        initializeClient();
        trackCurrent();
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(server, "server");
        Minecraft mc = Minecraft.getInstance();
        if (mc.getSingleplayerServer() != null) throw reject("Additional sessions support multiplayer servers only.");
        if (closing) throw reject("Sessions are closing. Please wait.");
        if (!manual && active == null) throw reject("请先加入多人服务器。");
        if (clients.size() >= MAX_SESSIONS) throw reject("At most three accounts can be connected at once.");
        String address = normalizeServer(server.ip);
        for (ClientSession existing : clients) {
            if (!normalizeServer(existing.server.ip).equals(address)) {
                throw reject("All accounts must connect to the same server and port.");
            }
            if (existing.identity.user.getProfileId().equals(user.getProfileId())
                    || existing.identity.user.getName().equalsIgnoreCase(user.getName())) {
                throw reject("That account is already connected or connecting.");
            }
        }
        if (active != null && !active.ready()) throw reject("Wait for the current account to finish joining.");
        // Fabric and NeoForge accumulate split registry-sync packets in process-global handlers.
        if (clients.stream().anyMatch(session -> session.joinCompletion != null))
            throw reject("Wait for the other account to finish joining before adding another account.");
        if (mc.getOverlay() != null) throw reject("Wait for the resource reload to finish before adding an account.");
        if (active == null && ((MinecraftSessionAccess) mc).basalt$sessionsPending() != null) {
            throw reject("Another connection is already being opened.");
        }

        boolean reservation;
        // Observation on Netty and admission use the same monitor. Reserve before constructing
        // a listener/addon/channel, and retain the reservation until registration or rollback.
        synchronized (compatibility) {
            for (ClientSession existing : clients) {
                if (compatibility.hasServerPacks(existing.connection)) {
                    throw reject("Additional accounts currently require a server without server resource-pack prompts or downloads.");
                }
            }
            if (hasServerPacks(mc)) throw reject("Finish or remove the server resource packs before adding an account.");
            reservation = !clients.isEmpty();
            if (reservation) compatibility.reserveAdmission();
        }
        // Copying every registry tag is only needed when switching between accounts.
        // Keep the normal first-server-join path free of this synchronous scan.
        try {
            captureTagsSnapshot(active);
            connectSession(user, server, manual, completion);
        } finally {
            if (reservation) compatibility.releaseAdmission();
        }
    }

    private void connectSession(User user, ServerData server, boolean manual, CompletableFuture<UUID> completion) {
        Minecraft mc = Minecraft.getInstance();
        ServerData ownServer = new ServerData(server.name, server.ip, server.isLan());
        ownServer.copyFrom(server);
        SessionIdentity identity = SessionIdentity.create(mc, user, ownServer.ip);
        SessionRenderContext render;
        try {
            render = SessionRenderContext.create(mc);
        } catch (RuntimeException failure) {
            identity.close();
            throw reject("Could not create the account's render context.");
        }
        ClientSession session;
        try {
            session = new ClientSession(identity, new Gui(mc, mc.getItemRenderer()), ownServer, render);
            session.connection = new Connection(PacketFlow.CLIENTBOUND);
        } catch (RuntimeException failure) {
            render.close();
            identity.close();
            throw reject("Could not initialize the account's connection.");
        }
        session.joinCompletion = completion;
        session.switchFrom = manual && active != null ? active.id : null;
        clients.add(session);
        connections.put(session.connection, session);
        try {
            if (active == null) {
                // The first manual connection has no foreground player to preserve.
                active = session;
                bind(session);
                session.connectingScreen = new GenericDirtMessageScreen(Component.literal("Connecting " + user.getName() + "…"));
                mc.setScreen(session.connectingScreen);
            }
            // Additional logins, including manual switches, load off-screen until ready.
            inSession(session, () -> prepareLogin(session));
            ServerAddress host = ServerAddress.parseString(ownServer.ip.trim());
            boolean nativeTransport = mc.options.useNativeTransport();
            status = "Connecting " + user.getName() + "…";
            publish();
            completion.whenComplete((id, failure) -> {
                if (completion.isCancelled()) mc.execute(() -> {
                    if (!closing && !session.closed && session.joinCompletion == completion) {
                        closeSession(session, false);
                        publish();
                    }
                });
            });
            ClientHandshakePacketListenerImpl listener = session.loginListener;
            Util.ioPool().execute(() -> openConnection(session, listener, host, nativeTransport));
        } catch (RuntimeException failure) {
            status = "Could not open that account's connection.";
            completion.completeExceptionally(new IllegalStateException(status));
            closeSession(session, false);
            publish();
        }
    }

    private void prepareLogin(ClientSession session) {
        Minecraft mc = Minecraft.getInstance();
        Connection connection = session.connection;
        mc.prepareForMultiplayer();
        session.loginListener = new ClientHandshakePacketListenerImpl(connection, mc,
                    session.server, new TitleScreen(), false, null,
                    message -> session.state = friendly(message.getString()));
    }

    private void openConnection(ClientSession session, ClientHandshakePacketListenerImpl listener,
                                ServerAddress host, boolean nativeTransport) {
        try {
            InetSocketAddress address = ServerNameResolver.DEFAULT.resolveAddress(host)
                    .orElseThrow(() -> new IllegalStateException("Unresolved server")).asInetSocketAddress();
            if (session.closed) return;
            Connection connection = session.connection;
            var channel = Connection.connect(address, nativeTransport, connection).syncUninterruptibly().channel();
            // The connect future can complete before channelActive installs HANDSHAKING.
            // Keep both writes on the event loop so the LOGIN switch cannot race read registration.
            channel.eventLoop().submit(() -> {
                if (session.closed) {
                    channel.close();
                    return;
                }
                connection.setListener(listener);
                connection.send(new ClientIntentionPacket(host.getHost(), host.getPort(), ConnectionProtocol.LOGIN));
                User user = session.identity.user;
                connection.send(new ServerboundHelloPacket(user.getName(), Optional.ofNullable(user.getProfileId())));
            }).syncUninterruptibly();
        } catch (Exception failure) {
            // Exception messages may contain credentials or URL query strings; expose neither.
            requestClose(session, "Could not connect this account to the server.");
            if (session.connection != null) session.connection.disconnect(Component.literal("Connection failed"));
            LOGGER.warn("An additional session connection failed ({})", failure.getClass().getSimpleName());
        }
    }

    public void activate(UUID id) {
        requireClientThread();
        Screen menu = isSessionMenu(Minecraft.getInstance().screen) ? Minecraft.getInstance().screen : null;
        ClientSession target = find(id);
        if (target == null) throw reject("That session is no longer connected.");
        if (target == active) return;
        if (!target.ready() || target.disconnectQueued.get() || target.joinCompletion != null)
            throw reject("That account is still joining or changing worlds.");
        SessionIsolation.rebindForegroundModules(() -> {
            ClientSession previous = active;
            if (previous != null) {
                release(previous);
                capture(previous);
                previous.screen = null;
            }
            active = target;
            bind(target);
            finishActivation(target);
            if (menu != null) {
                Minecraft.getInstance().setScreen(menu);
                capture(target);
            }
        });
        status = "Controlling " + target.identity.user.getName() + ".";
        publish();
    }

    public boolean cycle() {
        requireClientThread();
        Minecraft mc = Minecraft.getInstance();
        if (isBackgroundContext() || mc.player == null || (mc.screen != null && !isSessionMenu(mc.screen))) return false;
        trackCurrent();
        int start = clients.indexOf(active);
        if (start < 0) return false;
        for (int offset = 1; offset < clients.size(); offset++) {
            ClientSession candidate = clients.get((start + offset) % clients.size());
            if (candidate.ready() && candidate.joinCompletion == null && !candidate.disconnectQueued.get()) {
                activate(candidate.id);
                return true;
            }
        }
        return false;
    }

    public void close(UUID id) {
        requireClientThread();
        ClientSession session = find(id);
        if (session != null) {
            status = "Closed " + session.identity.user.getName() + ".";
            closeSession(session, true);
            publish();
        }
    }

    public void closeAll() {
        requireClientThread();
        if (closing || !initialized || clients.isEmpty()) return;
        closing = true;
        try {
            AIPlayer.shutdownActive();
            if (active != null) {
                SessionIsolation.resetForegroundModules();
                release(active);
            }
            for (ClientSession session : List.copyOf(clients)) {
                cleanup(() -> retire(session));
                failPendingJoin(session);
            }
            // Let vanilla tear down the currently bound world once; other worlds are disposed below.
            Minecraft mc = Minecraft.getInstance();
            cleanup(() -> mc.clearLevel(new TitleScreen()));
            cleanup(() -> mc.getDownloadedPackSource().clearServerPack());
            Screen menu = mc.screen;
            for (ClientSession session : List.copyOf(clients)) cleanup(() -> dispose(session));
            clients.clear();
            connections.clear();
            disconnects.clear();
            active = null;
            context.remove();
            restoreLauncher();
            SessionRegistryTags.clear();
            // Only the foreground menu was initialized. Never remove or tick a hidden loading screen.
            mc.screen = menu;
            if (!(menu instanceof TitleScreen)) mc.setScreen(new TitleScreen());
            status = "All account sessions are closed.";
            publish();
        } finally {
            closing = false;
        }
    }

    public void tick() {
        requireClientThread();
        if (!initialized || closing || ticking || isBackgroundContext()) return;
        ticking = true;
        try {
            initializeClient();
            trackCurrent();
            if (active != null) capture(active);
            for (ClientSession session : List.copyOf(clients)) {
                if (session.closed) continue;
                if (session != active && !session.disconnectQueued.get()) {
                    try {
                        inSession(session, () -> tickBackground(session));
                    } catch (RuntimeException failure) {
                        requestClose(session, "A background account stopped because its world could not be updated.");
                        LOGGER.warn("A background session tick failed ({})", failure.getClass().getSimpleName());
                    }
                }
                if (session.connection != null && !session.connection.isConnecting() && !session.connection.isConnected()) {
                    onDisconnected(session.connection);
                } else if (!session.ready() && System.nanoTime() - session.connectStarted > CONNECT_TIMEOUT
                        && (session.player == null || session.joinCompletion != null)) {
                    requestClose(session, "This account took too long to join the server.");
                }
                if (session.ready()) session.state = session.player.isDeadOrDying() ? "Dead" : "Connected";
            }
            ClientSession disconnected;
            while ((disconnected = disconnects.poll()) != null) {
                if (!disconnected.closed) {
                    status = disconnected.disconnectReason;
                    closeSession(disconnected, false);
                }
            }
            // Publish completions only after the temporary binding has unwound and disconnects have drained.
            for (ClientSession session : List.copyOf(clients)) {
                if (session.joinCompletion != null && !session.disconnectQueued.get() && session.ready()) finishJoin(session);
            }
            ClientSession foreground = active;
            if (foreground != null && foreground.ready()) {
                foreground.state = foreground.player.isDeadOrDying() ? "Dead" : "Connected";
                Minecraft mc = Minecraft.getInstance();
                if ((foreground.connectingScreen != null && mc.screen == foreground.connectingScreen) || mc.screen instanceof ReceivingLevelScreen) mc.setScreen(null);
                // Reconfiguration/respawn recreates LocalPlayer and its KeyboardInput.
                if (!(foreground.player.input instanceof KeyboardInput)) foreground.player.input = new KeyboardInput(mc.options);
            }
            publish();
        } finally {
            ticking = false;
        }
    }

    private void finishJoin(ClientSession session) {
        CompletableFuture<UUID> completion = session.joinCompletion;
        if (completion.isCancelled()) return;
        session.joinCompletion = null;
        if (session.screen instanceof ReceivingLevelScreen) session.screen = null;
        publish();
        // A subsequent manual switch supersedes an earlier in-flight request.
        if (session.switchFrom != null && active != null && session.switchFrom.equals(active.id)) {
            activate(session.id);
        } else if (session != active) {
            status = session.identity.user.getName() + " joined in the background.";
        }
        session.switchFrom = null;
        completion.complete(session.identity.user.getProfileId());
    }

    private void tickBackground(ClientSession session) {
        if (session.connection == null) return;
        if (session.level == null || session.player == null || session.gameMode == null
                || session.connection.getPacketListener() != session.player.connection) {
            session.connection.tick();
            return;
        }
        session.player.input = session.aiActor != null && session.aiActor.connected() ? session.aiActor.input() : session.idleInput;
        session.gameMode.tick(); // Includes Connection.tick, deferred packets, signing-key refresh, and load state.
        if (session.disconnectQueued.get() || session.joinCompletion != null && !session.ready()) return;
        long now = System.nanoTime();
        if (now < session.nextSimulation) return;
        session.nextSimulation = now + TimeUnit.MILLISECONDS.toNanos(50);
        session.level.pollLightUpdates();
        session.level.getChunkSource().getLightEngine().runLightUpdates();
        if (session.aiActor != null) session.aiActor.beforeTick();
        session.level.tickEntities(); // LocalPlayer sends position, teleport confirmations, and physics updates.
        session.level.tick(() -> true);
        session.gui.tick(false);
        session.identity.chat.tick();
        if (session.aiActor != null) session.aiActor.afterTick();
    }

    private void trackCurrent() {
        Minecraft mc = Minecraft.getInstance();
        if (active != null || mc.player == null || mc.level == null || mc.getSingleplayerServer() != null) return;
        ServerData server = mc.getCurrentServer();
        if (server == null) return;
        ClientSession session = new ClientSession(SessionIdentity.capture(mc), mc.gui, server,
                mc.levelRenderer == launcherRender.renderer ? launcherRender : SessionRenderContext.current(mc));
        session.connection = mc.player.connection.getConnection();
        session.state = "Connected";
        active = session;
        clients.add(session);
        connections.put(session.connection, session);
        capture(session);
        status = "Controlling " + session.identity.user.getName() + ".";
        publish();
    }

    private void captureTagsSnapshot(ClientSession session) {
        if (session == null || session.tags != null || session.player == null || session.player.connection == null) return;
        session.tags = SessionRegistryTags.capture(session.player.connection.registryAccess());
    }

    private void capture(ClientSession session) {
        Minecraft mc = Minecraft.getInstance();
        session.level = mc.level;
        session.player = mc.player;
        session.gameMode = mc.gameMode;
        session.camera = mc.cameraEntity;
        session.crosshair = mc.crosshairPickEntity;
        session.hitResult = mc.hitResult;
        session.screen = mc.screen;
        session.identity.reporting = mc.getReportingContext();
        session.playAddon = FabricNetworkingSessionAccess.basalt$sessionsPlay();
        if (session.player != null) {
            session.viewDistance = ((ClientSessionAccess) session.player.connection).basalt$sessionsViewDistance();
        }
    }

    private void bind(ClientSession session) {
        Minecraft mc = Minecraft.getInstance();
        session.identity.bind(mc);
        FabricNetworkingSessionAccess.basalt$sessionsPlay(session.playAddon);
        ((MinecraftSessionAccess) mc).basalt$sessionsGui(session.gui);
        mc.level = session.level;
        mc.player = session.player;
        mc.gameMode = session.gameMode;
        mc.cameraEntity = session.camera == null ? session.player : session.camera;
        mc.crosshairPickEntity = session.crosshair;
        mc.hitResult = session.hitResult;
        // Direct assignment deliberately avoids screen/mouse/narrator callbacks during a temporary bind.
        mc.screen = session.screen;
        session.render.bind(mc);
        mc.getEntityRenderDispatcher().setLevel(session.level);
        mc.getBlockEntityRenderDispatcher().setLevel(session.level);
        ((MinecraftSessionAccess) mc).basalt$sessionsPending(session.player == null ? session.connection : null);
        mc.options.setServerRenderDistance(session.viewDistance);
        if (session.tags != null) session.tags.bind();
    }

    private void inSession(ClientSession session, Runnable action) {
        requireClientThread();
        if (session.closed || session.disconnectQueued.get()) return;
        ClientSession previous = context.get() == null ? active : context.get();
        ClientSession previousContext = context.get();
        if (previous == session) {
            try {
                action.run();
            } finally {
                capture(session);
            }
            return;
        }
        if (previous != null) capture(previous);
        context.set(session);
        try {
            bind(session);
            action.run();
        } finally {
            try {
                capture(session);
            } finally {
                if (previousContext == null) context.remove();
                else context.set(previousContext);
                if (previous != null && !previous.closed) bind(previous);
                else if (active != null && !active.closed) bind(active);
                else restoreLauncher();
            }
        }
    }

    /** Called from the 1.20.1 Connection dispatch hook, including packets without a PacketUtils guard. */
    public void dispatch(PacketListener listener, Runnable action) {
        if (usesNativePacketHandling(listener)) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.isSameThread()) action.run();
            else mc.execute(action);
            return;
        }
        Connection connection = listenerConnection(listener);
        ClientSession session = connection == null ? null : connections.get(connection);
        if (session == null) {
            if (connection == null || !retired.contains(connection)) action.run();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread()) {
            mc.execute(() -> inSession(session, action));
        } else {
            inSession(session, action);
        }
    }

    /** Preserve normal loader/mod dispatch and error handling for the foreground connection. */
    public boolean usesNativePacketHandling(PacketListener listener) {
        Connection connection = listenerConnection(listener);
        ClientSession session = connection == null ? null : connections.get(connection);
        return (connection == null || !retired.contains(connection))
                && (session == null || session == active && connections.size() == 1 && !compatibility.admitting());
    }

    /** 1.20 packets can own pooled buffers; discarded queued work must release them. */
    public void dispatchPacket(PacketListener listener, Packet<?> packet, Runnable action) {
        Connection connection = listenerConnection(listener);
        ClientSession session = connection == null ? null : connections.get(connection);
        if (session == null) {
            if (connection != null && retired.contains(connection)) discardPacket(packet);
            else action.run();
            return;
        }
        Runnable owned = () -> {
            if (session.closed || session.disconnectQueued.get()) discardPacket(packet);
            else inSession(session, action);
        };
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread()) owned.run();
        else mc.execute(owned);
    }

    public void discardPacket(Packet<?> packet) {
        net.minecraft.network.FriendlyByteBuf data = null;
        if (packet instanceof ClientboundCustomPayloadPacket) {
            CustomPayloadSessionAccess payload = (CustomPayloadSessionAccess) packet;
            data = payload.basalt$sessionsData();
        } else if (packet instanceof ClientboundCustomQueryPacket query) {
            data = query.getData();
        }
        if (data != null && data.refCnt() > 0) data.release();
    }

    /** Login callbacks can enqueue more work after the packet handler returns to the foreground. */
    public Runnable backgroundTask(Runnable action) {
        ClientSession owner = context.get();
        if (owner == null || owner == active) return action;
        return () -> inSession(owner, action);
    }

    /** Capture a stable owner before an asynchronous task leaves its packet handler. */
    public Runnable contextualTask(PacketListener listener, Runnable action) {
        if (usesNativePacketHandling(listener)) return action;
        Connection connection = listenerConnection(listener);
        ClientSession session = connection == null ? null : connections.get(connection);
        if (session != null) return () -> inSession(session, action);
        if (connection != null && retired.contains(connection)) return () -> {};
        // A vanilla callback may be queued before trackCurrent adopts its connection.
        if (connection != null) return () -> dispatch(listener, action);
        return action;
    }

    /** Native 1.20 mixins use this recursion guard for asynchronous signing callbacks. */
    public boolean routeTask(PacketListener listener, Runnable action) {
        Connection connection = listenerConnection(listener);
        ClientSession session = connection == null ? null : connections.get(connection);
        if (session == null) return connection != null && retired.contains(connection);
        if (Minecraft.getInstance().isSameThread() && boundSession() == session) return false;
        dispatch(listener, action);
        return true;
    }

    /** Runs before packet handlers can change shared resource-pack state or registry tags. */
    public boolean rejectUnsupportedPacket(PacketListener listener, Packet<?> packet) {
        Connection connection = listenerConnection(listener);
        if (connection == null) return false;
        if (retired.contains(connection)) return true;
        ClientSession owner;
        String reason = null;
        boolean shared;
        synchronized (compatibility) {
            owner = connections.get(connection);
            shared = connections.size() > 1 || compatibility.admitting();
            if (packet instanceof ClientboundResourcePackPacket) {
                compatibility.sawServerPack(connection);
                if (compatibility.admitting() && connections.size() < 2) {
                    reason = "A server resource pack arrived while another account was being admitted. Reconnect with one account.";
                }
            } else if (packet instanceof ClientboundUpdateTagsPacket tags
                    && !compatibility.observeTags(connection, tags, connections.keySet())) {
                reason = "This account received different shared registry tags. Multiple sessions require identical server tags.";
            }
        }
        if (reason != null && owner != null && shared) {
            requestClose(owner, reason);
            connection.disconnect(Component.literal(reason));
            return true;
        }
        return false;
    }

    /** Keep late payload callbacks from retired connections away from Fabric's registered handlers. */
    public boolean rejectCustomPayload(Connection connection, net.minecraft.resources.ResourceLocation channel) {
        return retired.contains(connection);
    }

    public net.minecraft.client.telemetry.ClientTelemetryManager loginTelemetry(Connection connection,
            net.minecraft.client.telemetry.ClientTelemetryManager fallback) {
        ClientSession owner = connections.get(connection);
        return owner == null ? fallback : owner.identity.telemetry;
    }

    public User loginUser(Connection connection, User fallback) {
        ClientSession session = connections.get(connection);
        return session == null ? fallback : session.identity.user;
    }

    public void receivedPosition(ClientPacketListener listener) {
        ClientSession session = connections.get(listener.getConnection());
        if (session != null && session.joinCompletion != null && session.firstPositionAt == 0) {
            session.firstPositionAt = System.nanoTime();
        }
    }

    public void receivedPlayerState(ClientPacketListener listener) {
        ClientSession session = connections.get(listener.getConnection());
        if (session != null && session.joinCompletion != null) session.receivedPlayerState = true;
    }

    /** Save the server's reason before Connection closes its channel and publishes the reason. */
    public void serverDisconnect(PacketListener listener, Component reason) {
        Connection connection = listenerConnection(listener);
        ClientSession session = connection == null ? null : connections.get(connection);
        if (session != null && session != active) requestClose(session, reason.getString());
    }

    public void captureTags(ClientPacketListener listener) {
        if (!Minecraft.getInstance().isSameThread()) return;
        ClientSession session = connections.get(listener.getConnection());
        if (session != null && !session.closed && (session != active || clients.size() > 1)) {
            session.tags = SessionRegistryTags.capture(listener.registryAccess());
        }
    }

    /** Connection.handleDisconnection can be reached from either a foreground or background tick. */
    public boolean onDisconnected(Connection connection) {
        ClientSession session = connections.get(connection);
        if (session == null) return retired.contains(connection);
        // Netty can complete the connect future before channelActive installs the channel.
        if (connection.isConnecting() || connection.isConnected()) return true;
        // A sole foreground connection uses vanilla's normal disconnect screen and reason.
        // Its clearLevel callback still performs the managed resource cleanup.
        if (session == active && connections.size() == 1 && !compatibility.admitting()) return false;
        Component reason = connection.getDisconnectedReason();
        requestClose(session, reason == null ? "An account disconnected from the server." : friendly(reason.getString()));
        return true;
    }

    private void requestClose(ClientSession session, String reason) {
        if (session.closed || !session.disconnectQueued.compareAndSet(false, true)) return;
        String token = session.identity.user.getAccessToken();
        session.disconnectReason = friendly(token != null && token.length() >= 8 && reason != null
                ? reason.replace(token, "[redacted]") : reason);
        session.state = "Disconnected";
        disconnects.add(session);
    }

    public boolean handleResourcePack(Connection connection, ClientboundResourcePackPacket packet) {
        requireClientThread();
        ClientSession session = connections.get(connection);
        if (session == null || clients.size() < 2) return false;
        // DownloadedPackSource is process-global. Do not change another account's installed packs.
        connection.send(new ServerboundResourcePackPacket(ServerboundResourcePackPacket.Action.DECLINED));
        if (packet.isRequired()) {
            String reason = "This account requires a server resource pack. Close the other sessions before joining it.";
            requestClose(session, reason);
            connection.disconnect(Component.literal(reason));
        }
        return true;
    }

    public boolean suppressPackPop(Connection connection) {
        return connections.containsKey(connection) && clients.size() > 1;
    }

    public boolean rejectTransfer(Connection connection) {
        ClientSession session = connections.get(connection);
        if (session == null) return false;
        String reason = "Server transfers are unavailable while account sessions are managed. Reconnect directly.";
        requestClose(session, reason);
        connection.disconnect(Component.literal(reason));
        return true;
    }

    /** Avoids vanilla's forced render tick and shared-engine teardown inside packet handling. */
    public boolean setSessionLevel(ClientLevel level) {
        if (boundSession() == null || closing) return false;
        Minecraft mc = Minecraft.getInstance();
        mc.level = level;
        mc.levelRenderer.setLevel(level);
        mc.getBlockEntityRenderDispatcher().setLevel(level);
        if (!isBackgroundContext()) {
            mc.particleEngine.setLevel(level);
            mc.gameRenderer.resetData();
            mc.updateTitle();
        }
        return true;
    }

    public boolean clearSessionLevel(Screen screen) {
        ClientSession session = boundSession();
        if (session == null || closing) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.connection.close();
        mc.gameMode = null;
        mc.player = null;
        mc.cameraEntity = null;
        setSessionLevel(null);
        ((MinecraftSessionAccess) mc).basalt$sessionsPending(session.connection);
        mc.setScreen(screen);
        session.connectStarted = System.nanoTime();
        session.state = "Reconfiguring";
        return true;
    }

    public boolean beforeDisconnect(Screen screen) {
        if (closing || !initialized || clients.isEmpty()) return false;
        if (isBackgroundContext()) {
            requestClose(context.get(), "A background account disconnected.");
        } else {
            closeAll();
            Minecraft.getInstance().setScreen(screen);
        }
        return true;
    }

    public void reloadRenderContexts() {
        if (!initialized || closing) return;
        requireClientThread();
        for (ClientSession session : List.copyOf(clients)) {
            if (!session.closed && session.render.owned()) inSession(session, () -> session.render.reload(Minecraft.getInstance()));
        }
    }

    private ClientSession boundSession() {
        return context.get() == null ? active : context.get();
    }

    private void finishActivation(ClientSession session) {
        Minecraft mc = Minecraft.getInstance();
        Screen screen = session.screen;
        // Clear the raw context pointer before invoking real foreground screen lifecycle callbacks.
        mc.screen = null;
        mc.getSoundManager().stop();
        mc.particleEngine.setLevel(session.level);
        mc.gameRenderer.resetData();
        mc.gameRenderer.checkEntityPostEffect(session.camera == null ? session.player : session.camera);
        session.render.resize(mc);
        mc.setCameraEntity(session.camera == null ? session.player : session.camera);
        if (session.player != null) session.player.input = new KeyboardInput(mc.options);
        AIPlayer.foregroundAccountChanged(session.identity.user.getProfileId());
        mc.crosshairPickEntity = null;
        mc.hitResult = null;
        ((MinecraftSessionAccess) mc).basalt$sessionsUseDelay(0);
        ((MinecraftSessionAccess) mc).basalt$sessionsMissTime(0);
        mc.setScreen(screen == session.connectingScreen || screen instanceof ReceivingLevelScreen ? null : screen);
        mc.updateTitle();
    }

    private void release(ClientSession session) {
        Minecraft mc = Minecraft.getInstance();
        // Caller guarantees this session is still bound, including its connection and game mode.
        if (session.player != null && mc.player == session.player) {
            if (session.gameMode != null) {
                session.gameMode.stopDestroyBlock();
                session.gameMode.releaseUsingItem(session.player);
            }
            session.player.setSprinting(false);
            session.player.setShiftKeyDown(false);
            session.connection.send(new ServerboundPlayerCommandPacket(session.player, ServerboundPlayerCommandPacket.Action.STOP_SPRINTING));
            session.connection.send(new ServerboundPlayerCommandPacket(session.player, ServerboundPlayerCommandPacket.Action.RELEASE_SHIFT_KEY));
            session.player.input = session.idleInput;
            session.player.xxa = 0;
            session.player.zza = 0;
            if (session.player.containerMenu != session.player.inventoryMenu) session.player.closeContainer();
        }
        KeyMapping.releaseAll();
        mc.mouseHandler.releaseMouse();
    }

    private void closeSession(ClientSession session, boolean explicit) {
        if (session.closed) return;
        Minecraft mc = Minecraft.getInstance();
        if (active != null) capture(active);
        if (session == active && clients.stream().noneMatch(other -> other != session
                && other.joinCompletion == null && !other.disconnectQueued.get())) {
            String lastStatus = status;
            closeAll();
            status = lastStatus;
            return;
        }
        boolean foreground = session == active;
        ClientSession replacement = foreground ? clients.stream().filter(other -> other != session
                && !other.closed && other.ready() && other.joinCompletion == null && !other.disconnectQueued.get())
                .findFirst().orElse(null) : null;
        if (replacement != null) {
            SessionIsolation.rebindForegroundModules(() -> retireAndBind(session, explicit, replacement));
        } else {
            if (foreground) SessionIsolation.resetForegroundModules();
            retireAndBind(session, explicit, null);
        }
    }

    private void retireAndBind(ClientSession session, boolean explicit, ClientSession replacement) {
        Minecraft mc = Minecraft.getInstance();
        boolean foreground = session == active;
        if (foreground) {
            release(session);
        }
        retire(session);
        clients.remove(session);
        if (foreground) active = null;
        dispose(session);
        if (foreground) {
            active = replacement != null ? replacement : clients.stream().filter(other -> !other.closed
                            && other.joinCompletion == null && !other.disconnectQueued.get())
                    .min(java.util.Comparator.comparing(other -> !other.ready())).orElse(null);
        }
        if (active != null) {
            bind(active);
            if (foreground) finishActivation(active);
        } else {
            restoreLauncher();
            if (explicit) mc.setScreen(new TitleScreen());
        }
        failPendingJoin(session);
    }

    private void failPendingJoin(ClientSession session) {
        CompletableFuture<UUID> completion = session.joinCompletion;
        session.joinCompletion = null;
        if (completion != null && !completion.isDone()) {
            publish();
            String reason = session.disconnectQueued.get() ? session.disconnectReason : "账号连接已关闭。";
            completion.completeExceptionally(new IllegalStateException(reason));
        }
    }

    private void retire(ClientSession session) {
        if (session.aiActor != null) { session.aiActor.close(); session.aiActor = null; }
        session.closed = true;
        session.state = "Closed";
        if (session.connection != null) {
            retired.add(session.connection);
            connections.remove(session.connection);
            compatibility.remove(session.connection);
            session.connection.disconnect(Component.translatable("disconnect.quitting"));
        }
    }

    private void dispose(ClientSession session) {
        ClientSession previousContext = context.get();
        context.set(session);
        try {
            bind(session);
            if (session.connection != null) {
                PacketListener listener = session.connection.getPacketListener();
                if (listener instanceof ClientPacketListener play) cleanup(play::close);
            }
            cleanup(session.gui::onDisconnected);
        } catch (RuntimeException failure) {
            LOGGER.warn("An account resource cleanup failed ({})", failure.getClass().getSimpleName());
        } finally {
            cleanup(session.render::close);
            cleanup(session.identity::close);
            if (previousContext == null) context.remove();
            else context.set(previousContext);
        }
        session.level = null;
        session.player = null;
        session.gameMode = null;
        session.camera = null;
        session.crosshair = null;
        session.hitResult = null;
        session.screen = null;
        session.tags = null;
        session.loginListener = null;
    }

    private static void cleanup(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException failure) {
            LOGGER.warn("An account resource cleanup failed ({})", failure.getClass().getSimpleName());
        }
    }

    private void restoreLauncher() {
        if (launcherIdentity == null) return;
        Minecraft mc = Minecraft.getInstance();
        launcherIdentity.bind(mc);
        launcherRender.bind(mc);
        FabricNetworkingSessionAccess.basalt$sessionsPlay(null);
        ((MinecraftSessionAccess) mc).basalt$sessionsGui(launcherGui);
        ((MinecraftSessionAccess) mc).basalt$sessionsPending(null);
        mc.level = null;
        mc.player = null;
        mc.gameMode = null;
        mc.cameraEntity = null;
        mc.crosshairPickEntity = null;
        mc.hitResult = null;
        mc.getEntityRenderDispatcher().setLevel(null);
        mc.getBlockEntityRenderDispatcher().setLevel(null);
    }

    private ClientSession find(UUID id) {
        return clients.stream().filter(session -> session.id.equals(id)).findFirst().orElse(null);
    }

    private void publish() {
        views = clients.stream().map(session -> new SessionView(session.id, session.identity.user.getName(),
                session.state, session == active, session.ready())).toList();
    }

    private IllegalStateException reject(String message) {
        status = message;
        return new IllegalStateException(message);
    }

    private static Connection listenerConnection(PacketListener listener) {
        if (listener instanceof CommonSessionAccess common) return common.basalt$sessionsConnection();
        if (listener instanceof HandshakeSessionAccess handshake) return handshake.basalt$sessionsConnection();
        return null;
    }

    /** DNS-free host/default-port normalization; different ports always remain distinct. */
    private static String normalizeServer(String address) {
        if (address == null || address.isBlank()) throw new IllegalArgumentException("A server address is required.");
        ServerAddress parsed = ServerAddress.parseString(address.trim());
        String host = parsed.getHost().toLowerCase(Locale.ROOT);
        if (!host.contains(":")) host = IDN.toASCII(host);
        while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        if (host.isEmpty()) throw new IllegalArgumentException("The server address is invalid.");
        return "[" + host + "]:" + parsed.getPort();
    }

    private static boolean hasServerPacks(Minecraft mc) {
        DownloadedPacksSessionAccess source = (DownloadedPacksSessionAccess) mc.getDownloadedPackSource();
        return source.basalt$sessionsPack() != null || source.basalt$sessionsDownload() != null;
    }

    private static boolean isSessionMenu(Screen screen) {
        return screen instanceof IndependentUiScreen ui && ui.page() == IndependentUiScreen.Page.ACCOUNTS
                || screen != null && screen.getClass().getPackageName().equals("mc.basalt.client.session.ui");
    }

    private static String friendly(String message) {
        if (message == null || message.isBlank()) return "An account disconnected from the server.";
        String text = message.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", "").strip();
        return text.length() > 300 ? text.substring(0, 300) + "…" : text;
    }

    private static void requireClientThread() {
        if (!Minecraft.getInstance().isSameThread()) throw new IllegalStateException("Account sessions must be changed on the client thread.");
    }
}
