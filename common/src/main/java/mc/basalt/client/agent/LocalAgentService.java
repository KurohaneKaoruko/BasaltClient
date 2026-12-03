package mc.basalt.client.agent;

import mc.basalt.client.system.modules.ai.AIControl;

/**
 * Compatibility for existing client lifecycle hooks. The AIControl module owns the only listener
 * and task executor; these hooks never start a separate service or execute a second tick loop.
 */
public final class LocalAgentService {
    private LocalAgentService() {}

    public static void ensureStarted() {
        // Starting a network listener requires explicitly enabling the AIControl module.
    }

    public static void clientTick() {
        // AIControl receives the existing event bus tick directly.
    }

    public static boolean emergencyStop() {
        return AIControl.emergencyStop();
    }

    public static boolean handleEmergencyStopKey(int key, int action) {
        return AIControl.handleEmergencyStopKey(key, action);
    }

    public static void shutdown() {
        AIControl.shutdownActive();
    }
}
