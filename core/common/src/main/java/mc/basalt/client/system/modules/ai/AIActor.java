package mc.basalt.client.system.modules.ai;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** One identity-owned target; only an explicitly started task may control that account's input. */
public interface AIActor extends AutoCloseable {
    String REOBSERVE = "script:reobserve";
    record Frame(Level level, UUID id, Vec3 position, String json, boolean alive) { }
    Frame frame();
    String name();
    double radius();
    String message();
    default boolean connected() { return frame() != null; }
    default boolean remoteAccount() { return false; }
    default boolean controlsForeground() { return false; }
    default boolean waitingForScreen() { return false; }
    default String targetDescription() { return "an additional AI player in the user's singleplayer world"; }
    CompletableFuture<String> execute(AIControlService.PlannedAction action, Vec3 origin, int tickBudget);
    default CompletableFuture<AIScriptTask.Sample> observeScript(AIScriptTask.Request request) {
        return CompletableFuture.completedFuture(AIScriptTask.Sample.blocked("该角色暂不支持固定任务。"));
    }
    default boolean supportsStations() { return false; }
    default void station(AIStationScript.Run run) { }
    default void scriptSafety(AIScriptTask.Config config) { }
    CompletableFuture<Boolean> sendChat(String message, Set<UUID> audience, BooleanSupplier allowed);
    void pause(boolean paused);
    void stopActions();
    @Override void close();
}
