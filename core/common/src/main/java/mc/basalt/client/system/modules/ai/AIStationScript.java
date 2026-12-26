package mc.basalt.client.system.modules.ai;

import com.google.gson.JsonObject;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

/** Installed client addons supply one controller per task. Calls run in the selected account's context. */
public interface AIStationScript {
    record Progress(int quantity, String phase, String message, boolean terminal, boolean successful) {
        public static Progress active(int count, String phase, String message) {
            return new Progress(count, phase, message, false, false);
        }
    }
    /** Perform at most one interaction and re-read actual game state on the next call. */
    Progress step(ClientLevel level, LocalPlayer player, MultiPlayerGameMode mode, Vec3 origin);
    default boolean owns(LocalPlayer player) { return false; }
    default void release(LocalPlayer player) { }

    final class Run {
        private final AIScriptTask.Config config;
        private final AIStationScript controller;
        private volatile Progress progress = Progress.active(0, "准备设备", "检查所选账号的设备和材料。");
        Run(AIScriptTask.Config config, AIStationScript controller) {
            this.config = config;
            this.controller = controller;
        }
        String phase() { return progress.phase(); }
        boolean owns(LocalPlayer player) { return controller.owns(player); }
        void release(LocalPlayer player) { controller.release(player); }
        String execute(AIScriptTask.Config active, ClientLevel level, LocalPlayer player, MultiPlayerGameMode mode, Vec3 origin) {
            if (active != config || progress.terminal()) return "设备任务已结束或账号任务发生变化。";
            Progress next = controller.step(level, player, mode, origin);
            if (next == null || next.quantity() < progress.quantity() || next.quantity() > config.limit()) return "设备任务进度无效。";
            progress = next;
            return "";
        }
        AIScriptTask.Decision decision() {
            Progress p = progress;
            return new AIScriptTask.Decision(p.terminal() ? null : AIScriptTask.action("script_station", 5, 0, 0, 0, 0, 0, 0, 0),
                    p.terminal(), p.successful(), p.message());
        }
        JsonObject toJson() {
            Progress p = progress;
            JsonObject result = new JsonObject();
            result.addProperty("kind", config.kind()); result.addProperty("radius", config.radius());
            result.addProperty("limit", config.limit()); result.addProperty("seconds", config.seconds());
            result.addProperty("quantity", p.quantity()); result.addProperty("phaseLabel", p.phase());
            return result;
        }
    }
}
