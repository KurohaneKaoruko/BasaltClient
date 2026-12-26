package mc.basalt.client.agent;

import mc.basalt.client.system.modules.ai.AIControl;

/**
 * Compatibility for client lifecycle hooks. AI modules own their listeners and task executors;
 * these hooks never start a separate service or execute a second tick loop.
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
        mc.basalt.client.system.modules.ai.AIPlayer.shutdownActive();
        AIControl.shutdownActive();
        try {
            java.util.concurrent.CompletableFuture.allOf(AIControl.flushMemory(),
                    mc.basalt.client.system.modules.ai.AIPlayer.flushMemories()).get(3, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException unavailable) {
            mc.basalt.client.BasaltClient.LOG.warn("AI memory could not finish saving before shutdown");
        }
    }
}
