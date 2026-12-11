/* SPDX-License-Identifier: GPL-3.0-only
 * Same-JVM session-context design adapted from Tandem by releaseofliability
 * (GPL-3.0). Reimplemented for Fabric Minecraft 1.21.1 / Mojang mappings.
 */
package mc.basalt.client.session;

import com.mojang.logging.LogUtils;
import mc.basalt.client.mixin.session.ClientSessionAccess;
import mc.basalt.client.mixin.session.CommonSessionAccess;
import mc.basalt.client.mixin.session.DownloadedPacksSessionAccess;
import mc.basalt.client.mixin.session.FabricNetworkingSessionAccess;
import mc.basalt.client.mixin.session.HandshakeSessionAccess;
import mc.basalt.client.mixin.session.MinecraftSessionAccess;
import mc.basalt.client.mixin.session.ServerPacksSessionAccess;
import net.fabricmc.fabric.impl.networking.AbstractNetworkAddon;
import net.fabricmc.fabric.impl.networking.NetworkHandlerExtensions;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerNameResolver;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.resources.server.ServerPackManager;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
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
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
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
        // Fabric's client entrypoint runs partway through Minecraft's constructor: gameThread,
        // options, Gui, renderer, signing keys, and chat/social state do not exist yet.
        // Installing pure callbacks is safe here; capture the launcher after construction.
        SessionIsolation.install(this::isBackgroundContext, this::isForegroundConnection);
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

    public String status() {
        return status;
    }

    /** The original launcher identity, captured before any managed session can be installed. */
    public User launcherUser() {
        requireClientThread();
        initializeClient();
        return launcherIdentity.user;
    }

    public ServerData currentServer() {
        ClientSession foreground = active;
        return foreground == null ? null : foreground.server;
    }

    public boolean canConnect() {
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread() || closing || mc.getSingleplayerServer() != null || clients.size() >= MAX_SESSIONS) return false;
        if (active != null && compatibility.hasCustomPayloads(active.connection)) {
            status = "Additional accounts currently require a vanilla-compatible server without custom mod networking.";
            return false;
        }
        if (active != null && (compatibility.hasServerPacks(active.connection) || hasServerPacks(mc))) {
            status = "Additional accounts currently require a server without server resource packs.";
            return false;
        }
        if (mc.getOverlay() != null) return false;
        return active == null ? ((MinecraftSessionAccess) mc).basalt$sessionsPending() == null : active.ready();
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
        requireClientThread();
        initialize();
        initializeClient();
        trackCurrent();
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(server, "server");
        Minecraft mc = Minecraft.getInstance();
        if (mc.getSingleplayerServer() != null) throw reject("Additional sessions support multiplayer servers only.");
        if (closing) throw reject("Sessions are closing. Please wait.");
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
        if (mc.getOverlay() != null) throw reject("Wait for the resource reload to finish before adding an account.");
        if (active == null && ((MinecraftSessionAccess) mc).basalt$sessionsPending() != null) {
            throw reject("Another connection is already being opened.");
        }

        boolean reservation;
        // Observation on Netty and admission use the same monitor. Reserve before constructing
        // a listener/addon/channel, and retain the reservation until registration or rollback.
        synchronized (compatibility) {
            for (ClientSession existing : clients) {
                if (compatibility.hasCustomPayloads(existing.connection)) {
                    throw reject("Additional accounts currently require a vanilla-compatible server without custom mod networking.");
                }
                if (compatibility.hasServerPacks(existing.connection)) {
                    throw reject("Additional accounts currently require a server without server resource-pack prompts or downloads.");
                }
            }
            if (hasServerPacks(mc)) throw reject("Finish or remove the server resource packs before adding an account.");
            reservation = !clients.isEmpty();
            if (reservation) compatibility.reserveAdmission();
        }
        try {
            connectSession(user, server);
        } finally {
            if (reservation) compatibility.releaseAdmission();
        }
    }

    private void connectSession(User user, ServerData server) {
        Minecraft mc = Minecraft.getInstance();
        // Validation precedes allocations, module reset, key release, and any account change.
        ServerData ownServer = new ServerData(server.name, server.ip, server.type());
        ownServer.copyFrom(server);
        SessionIdentity identity = SessionIdentity.create(mc, user, ownServer.ip);
        SessionRenderContext render;
        try {
            render = SessionRenderContext.create(mc);
        } catch (RuntimeException failure) {
            identity.close();
            throw reject("Could not create the account's render context.");
        }
        ClientSession session = new ClientSession(identity, new Gui(mc), ownServer, render);
        ClientSession previous = active;
        try {
            // Blink and other module cleanup must flush/release against the OLD account.
            SessionIsolation.resetForegroundModules();
            if (previous != null) {
                release(previous);
                capture(previous);
                previous.screen = null;
            }
            clients.add(session);
            active = session;
            bind(session);
            mc.getSoundManager().stop();
            mc.particleEngine.setLevel(null);
            mc.gameRenderer.resetData();
            mc.prepareForMultiplayer();
            session.connectingScreen = new GenericMessageScreen(Component.literal("Connecting " + user.getName() + "…"));
            mc.setScreen(session.connectingScreen);
            session.screen = mc.screen;
            Connection connection = new Connection(PacketFlow.CLIENTBOUND);
            session.connection = connection;
            connections.put(connection, session);
            ((MinecraftSessionAccess) mc).basalt$sessionsPending(connection);
            if (clients.size() == 1) configurePacks(mc, ownServer, connection);
            ClientHandshakePacketListenerImpl listener = new ClientHandshakePacketListenerImpl(connection, mc,
                    ownServer, new TitleScreen(), false, null,
                    message -> session.state = friendly(message.getString()), null);
            session.loginListener = listener;
            ServerAddress host = ServerAddress.parseString(ownServer.ip.trim());
            boolean nativeTransport = mc.options.useNativeTransport();
            status = "Connecting " + user.getName() + "…";
            publish();
            // DNS and the channel connect are the only off-thread connection setup work.
            Util.ioPool().execute(() -> openConnection(session, listener, host, nativeTransport));
        } catch (RuntimeException failure) {
            status = "Could not open that account's connection.";
            if (clients.contains(session)) closeSession(session, false);
            else {
                render.close();
                identity.close();
                if (previous != null) bind(previous);
            }
            publish();
        }
    }

    private void openConnection(ClientSession session, ClientHandshakePacketListenerImpl listener,
                                ServerAddress host, boolean nativeTransport) {
        try {
            InetSocketAddress address = ServerNameResolver.DEFAULT.resolveAddress(host)
                    .orElseThrow(() -> new IllegalStateException("Unresolved server")).asInetSocketAddress();
            if (session.closed) return;
            Connection.connect(address, nativeTransport, session.connection).syncUninterruptibly();
            if (session.closed) {
                session.connection.disconnect(Component.literal("Connection cancelled"));
                return;
            }
            session.connectedOnce = true;
            session.connection.initiateServerboundPlayConnection(host.getHost(), host.getPort(), listener);
            User user = session.identity.user;
            session.connection.send(new ServerboundHelloPacket(user.getName(), user.getProfileId()));
        } catch (Exception failure) {
            // Exception messages may contain credentials or URL query strings; expose neither.
            requestClose(session, "Could not connect this account to the server.");
            if (session.connection != null) session.connection.disconnect(Component.literal("Connection failed"));
            LOGGER.warn("An additional session connection failed ({})", failure.getClass().getSimpleName());
        }
    }

    private static void configurePacks(Minecraft mc, ServerData server, Connection connection) {
        mc.getDownloadedPackSource().configureForServerControl(connection, switch (server.getResourcePackStatus()) {
            case ENABLED -> ServerPackManager.PackPromptStatus.ALLOWED;
            case DISABLED -> ServerPackManager.PackPromptStatus.DECLINED;
            case PROMPT -> ServerPackManager.PackPromptStatus.PENDING;
        });
    }

    public void activate(UUID id) {
        requireClientThread();
        Screen menu = isSessionMenu(Minecraft.getInstance().screen) ? Minecraft.getInstance().screen : null;
        ClientSession target = find(id);
        if (target == null) throw reject("That session is no longer connected.");
        if (target == active) return;
        if (!target.ready()) throw reject("That account is still joining or changing worlds.");
        SessionIsolation.resetForegroundModules();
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
            if (candidate.ready()) {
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
            if (active != null) {
                SessionIsolation.resetForegroundModules();
                release(active);
            }
            for (ClientSession session : List.copyOf(clients)) cleanup(() -> retire(session));
            // Let vanilla tear down the currently bound world once; other worlds are disposed below.
            Minecraft mc = Minecraft.getInstance();
            cleanup(() -> mc.disconnect(new TitleScreen()));
            cleanup(mc::clearDownloadedResourcePacks);
            for (ClientSession session : List.copyOf(clients)) cleanup(() -> dispose(session));
            clients.clear();
            connections.clear();
            disconnects.clear();
            active = null;
            context.remove();
            restoreLauncher();
            SessionRegistryTags.clear();
            // dispose() rebinds each session's screen after vanilla disconnects. Restore a menu
            // only after the final binding is cleared so vanilla never ticks with no player or UI.
            mc.setScreen(new TitleScreen());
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
                if (session.connection != null && session.connection.isConnected()) session.connectedOnce = true;
                if (session != active && !session.disconnectQueued.get()) {
                    try {
                        inSession(session, () -> tickBackground(session));
                    } catch (RuntimeException failure) {
                        requestClose(session, "A background account stopped because its world could not be updated.");
                        LOGGER.warn("A background session tick failed ({})", failure.getClass().getSimpleName());
                    }
                }
                if (session.connection != null && session.connectedOnce && !session.connection.isConnected()) {
                    onDisconnected(session.connection);
                } else if (!session.ready() && System.nanoTime() - session.connectStarted > CONNECT_TIMEOUT
                        && session.player == null) {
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
            ClientSession foreground = active;
            if (foreground != null && foreground.ready()) {
                foreground.state = foreground.player.isDeadOrDying() ? "Dead" : "Connected";
                Minecraft mc = Minecraft.getInstance();
                if (mc.screen == foreground.connectingScreen) mc.setScreen(null);
                // Reconfiguration/respawn recreates LocalPlayer and its KeyboardInput.
                if (!(foreground.player.input instanceof KeyboardInput)) foreground.player.input = new KeyboardInput(mc.options);
            }
            publish();
        } finally {
            ticking = false;
        }
    }

    private void tickBackground(ClientSession session) {
        if (session.connection == null) return;
        if (session.level == null || session.player == null || session.gameMode == null
                || session.connection.getPacketListener() != session.player.connection) {
            session.connection.tick();
            return;
        }
        session.player.input = session.idleInput;
        session.gameMode.tick(); // Includes Connection.tick, deferred packets, signing-key refresh, and load state.
        if (session.disconnectQueued.get()) return;
        long now = System.nanoTime();
        if (now < session.nextSimulation) return;
        session.nextSimulation = now + TimeUnit.MILLISECONDS.toNanos(50);
        session.level.tickRateManager().tick();
        session.level.pollLightUpdates();
        session.level.getChunkSource().getLightEngine().runLightUpdates();
        session.level.tickEntities(); // LocalPlayer sends position, teleport confirmations, and physics updates.
        session.level.tick(() -> true);
        session.gui.tick(false);
        session.identity.chat.tick();
    }

    private void trackCurrent() {
        Minecraft mc = Minecraft.getInstance();
        if (active != null || mc.player == null || mc.level == null || mc.getSingleplayerServer() != null) return;
        ServerData server = mc.getCurrentServer();
        if (server == null) return;
        ClientSession session = new ClientSession(SessionIdentity.capture(mc), mc.gui, server,
                mc.levelRenderer == launcherRender.renderer ? launcherRender : SessionRenderContext.current(mc));
        session.connection = mc.player.connection.getConnection();
        session.connectedOnce = true;
        session.state = "Connected";
        session.tags = SessionRegistryTags.capture(mc.player.connection.registryAccess());
        active = session;
        clients.add(session);
        connections.put(session.connection, session);
        capture(session);
        status = "Controlling " + session.identity.user.getName() + ".";
        publish();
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
        session.configurationAddon = FabricNetworkingSessionAccess.basalt$sessionsConfiguration();
        if (session.player != null) {
            session.viewDistance = ((ClientSessionAccess) session.player.connection).basalt$sessionsViewDistance();
        }
    }

    private void bind(ClientSession session) {
        Minecraft mc = Minecraft.getInstance();
        session.identity.bind(mc);
        FabricNetworkingSessionAccess.basalt$sessionsPlay(session.playAddon);
        FabricNetworkingSessionAccess.basalt$sessionsConfiguration(session.configurationAddon);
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

    /** Called at both 1.21.1 packet-dispatch sites, including packets without a PacketUtils guard. */
    public void dispatch(PacketListener listener, Runnable action) {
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

    /** Capture a stable owner before an asynchronous task leaves its packet handler. */
    public Runnable contextualTask(PacketListener listener, Runnable action) {
        Connection connection = listenerConnection(listener);
        ClientSession session = connection == null ? null : connections.get(connection);
        if (session != null) return () -> inSession(session, action);
        if (connection != null && retired.contains(connection)) return () -> {};
        // A vanilla callback may be queued before trackCurrent adopts its connection.
        if (connection != null) return () -> dispatch(listener, action);
        return action;
    }

    /** Runs before the packet handler or Fabric's payload receiver can mutate shared registries. */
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
            if (packet instanceof ClientboundCustomPayloadPacket custom
                    && !custom.payload().type().id().getNamespace().equals("minecraft")) {
                compatibility.sawCustomPayload(connection);
                reason = "Custom mod networking is not supported with multiple account sessions. Reconnect with one account.";
            } else if (packet instanceof ClientboundCustomQueryPacket) {
                compatibility.sawCustomPayload(connection);
                reason = "Custom mod login negotiation is not supported with multiple account sessions.";
            } else if (packet instanceof ClientboundResourcePackPushPacket) {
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

    /** Also guards Fabric's direct addon entry before RegistrySyncManager can accumulate data. */
    public boolean rejectCustomPayload(Connection connection, CustomPacketPayload payload) {
        if (retired.contains(connection)) return true;
        if (payload.type().id().getNamespace().equals("minecraft")) return false;
        ClientSession owner;
        boolean shared;
        synchronized (compatibility) {
            compatibility.sawCustomPayload(connection);
            owner = connections.get(connection);
            shared = connections.size() > 1 || compatibility.admitting();
        }
        if (owner == null || !shared) return false;
        String reason = "Custom mod registry/network payloads are unsupported with multiple account sessions.";
        requestClose(owner, reason);
        connection.disconnect(Component.literal(reason));
        return true;
    }

    public User loginUser(Connection connection, User fallback) {
        ClientSession session = connections.get(connection);
        return session == null ? fallback : session.identity.user;
    }

    public void captureTags(ClientPacketListener listener) {
        if (!Minecraft.getInstance().isSameThread()) return;
        ClientSession session = connections.get(listener.getConnection());
        if (session != null && !session.closed) session.tags = SessionRegistryTags.capture(listener.registryAccess());
    }

    /** Connection.handleDisconnection can be reached from either a foreground or background tick. */
    public boolean onDisconnected(Connection connection) {
        ClientSession session = connections.get(connection);
        if (session == null) return retired.contains(connection);
        // Vanilla calls this from pendingConnection.tick even while DNS/channel setup has
        // not created a channel yet. Do not turn an in-flight connect into a disconnect.
        if (connection.isConnected() || (!session.connectedOnce && connection.getDisconnectionDetails() == null)) return true;
        Component reason = connection.getDisconnectionDetails() == null ? null : connection.getDisconnectionDetails().reason();
        requestClose(session, reason == null ? "An account disconnected from the server." : friendly(reason.getString()));
        return true;
    }

    private void requestClose(ClientSession session, String reason) {
        if (session.closed) return;
        String token = session.identity.user.getAccessToken();
        session.disconnectReason = friendly(token != null && token.length() >= 8 && reason != null
                ? reason.replace(token, "[redacted]") : reason);
        session.state = "Disconnected";
        if (session.disconnectQueued.compareAndSet(false, true)) disconnects.add(session);
    }

    public boolean handleResourcePack(Connection connection, ClientboundResourcePackPushPacket packet) {
        requireClientThread();
        ClientSession session = connections.get(connection);
        if (session == null || clients.size() < 2) return false;
        // DownloadedPackSource is process-global. Do not change another account's installed packs.
        connection.send(new ServerboundResourcePackPacket(packet.id(), ServerboundResourcePackPacket.Action.DECLINED));
        if (packet.required()) {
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
        if (mc.player != null) mc.player.connection.clearLevel();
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
        mc.crosshairPickEntity = null;
        mc.hitResult = null;
        ((MinecraftSessionAccess) mc).basalt$sessionsUseDelay(0);
        ((MinecraftSessionAccess) mc).basalt$sessionsMissTime(0);
        mc.setScreen(screen == session.connectingScreen ? null : screen);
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
        if (session == active && clients.size() == 1) {
            String lastStatus = status;
            closeAll();
            status = lastStatus;
            return;
        }
        boolean foreground = session == active;
        if (foreground) {
            SessionIsolation.resetForegroundModules();
            release(session);
        }
        retire(session);
        clients.remove(session);
        if (foreground) active = null;
        dispose(session);
        if (foreground) {
            active = clients.stream().filter(ClientSession::ready).findFirst().orElse(null);
            if (active == null && !clients.isEmpty()) active = clients.getFirst();
        }
        if (active != null) {
            bind(active);
            if (foreground) finishActivation(active);
        } else {
            restoreLauncher();
            if (explicit) mc.setScreen(new TitleScreen());
        }
    }

    private void retire(ClientSession session) {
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
                if (listener instanceof NetworkHandlerExtensions extensions) {
                    AbstractNetworkAddon<?> addon = extensions.getAddon();
                    if (addon != null) cleanup(addon::handleDisconnect);
                }
                // The login addon is created before DNS/socket setup. On an early failure it
                // may never become the channel listener, but must still leave Fabric's registry.
                if (session.loginListener != listener && session.loginListener instanceof NetworkHandlerExtensions login) {
                    AbstractNetworkAddon<?> addon = login.getAddon();
                    if (addon != null) cleanup(addon::endSession);
                }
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
        session.playAddon = null;
        session.configurationAddon = null;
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
        FabricNetworkingSessionAccess.basalt$sessionsPlay(null);
        FabricNetworkingSessionAccess.basalt$sessionsConfiguration(null);
        launcherRender.bind(mc);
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
        ServerPackManager manager = source.basalt$sessionsManager();
        return !((ServerPacksSessionAccess) manager).basalt$sessionsPacks().isEmpty()
                || source.basalt$sessionsPendingReload() != null
                || source.basalt$sessionsSource() != DownloadedPacksSessionAccess.basalt$sessionsEmptySource();
    }

    private static boolean isSessionMenu(Screen screen) {
        return screen != null && screen.getClass().getPackageName().equals("mc.basalt.client.session.ui");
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
