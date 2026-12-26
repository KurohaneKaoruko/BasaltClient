package mc.basalt.client.system.modules.ai;

import net.minecraft.client.gui.screens.Screen;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Loader bridge exposes account metadata and isolated actors, never login credentials. */
public final class AIAccounts {
    public record Entry(UUID id, String name, boolean foreground, boolean ready) { }
    public record ManagedEntry(UUID id, String name, String source, boolean canLogin, boolean removable,
                               boolean connected, boolean ready, boolean foreground, boolean controlled,
                               boolean canConnect, String connectionHint) { }
    public enum AddMode { MICROSOFT, OFFLINE, TOKEN }
    public interface Provider {
        List<Entry> accounts();
        List<ManagedEntry> managedAccounts();
        AIActor attach(UUID account, double radius);
        void openManager(Screen parent);
        void openAddAccount(Screen parent, AddMode mode);
        default boolean canSwitchLauncherAccount() { return false; }
        default CompletableFuture<UUID> switchAccount(UUID account) { return unavailable(); }
        CompletableFuture<String> connectForAI(UUID account);
        default CompletableFuture<UUID> connectBackground(UUID account) {
            return connectForAI(account).thenApply(ignored -> account);
        }
        CompletableFuture<UUID> connectOfflineForAI(String name);
        void remove(UUID account);
    }
    private static Provider provider;
    private static final java.util.Set<UUID> controlled = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private AIAccounts() { }
    public static void install(Provider value) { provider = value; }
    public static List<Entry> entries() { return provider == null ? List.of() : provider.accounts(); }
    public static List<ManagedEntry> managedAccounts() { return provider == null ? List.of() : provider.managedAccounts(); }
    public static boolean available() { return provider != null; }
    private static CompletableFuture<UUID> unavailable() {
        return CompletableFuture.failedFuture(new IllegalStateException("账号连接不可用。"));
    }
    public static boolean canSwitchLauncherAccount() { return provider != null && provider.canSwitchLauncherAccount(); }
    public static CompletableFuture<UUID> switchAccount(UUID account) {
        return provider == null ? unavailable() : provider.switchAccount(account);
    }
    static CompletableFuture<UUID> connectBackground(UUID account) {
        return provider == null ? unavailable() : provider.connectBackground(account);
    }
    public static CompletableFuture<String> connectForAI(UUID account) {
        return provider == null ? CompletableFuture.failedFuture(new IllegalStateException("账号连接不可用。"))
                : provider.connectForAI(account);
    }
    public static CompletableFuture<UUID> connectOfflineForAI(String name) {
        return provider == null ? unavailable() : provider.connectOfflineForAI(name);
    }
    public static void remove(UUID account) { if (provider != null) provider.remove(account); }
    public static void openAddAccount(Screen parent, AddMode mode) {
        if (provider != null) provider.openAddAccount(parent, mode);
    }
    public static boolean controlled(UUID id) { return controlled.contains(id); }
    /** Client-side players are network replicas, so combat must match both kinds of AI by UUID. */
    public static boolean isManaged(UUID id) { return AIPlayerActor.isManaged(id); }
    /** Only server-created characters lack a real login. A connected account keeps its own mod data. */
    public static boolean isSimulated(net.minecraft.world.entity.player.Player player) { return player instanceof AIPlayerEntity; }
    public static void controlled(UUID id, boolean value) { if (value) controlled.add(id); else controlled.remove(id); }
    static AIActor attach(UUID id, double radius) {
        if (provider == null) throw new IllegalStateException("此加载器没有多账号连接支持");
        return provider.attach(id, radius);
    }
    public static void openManager(Screen parent) { if (provider != null) provider.openManager(parent); }
}
