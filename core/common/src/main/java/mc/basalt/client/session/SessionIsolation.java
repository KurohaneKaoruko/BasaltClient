package mc.basalt.client.session;

import mc.basalt.client.event.Event;
import mc.basalt.client.event.events.PacketEvent;
import mc.basalt.client.system.config.PresetManager;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import net.minecraft.network.Connection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.ArrayList;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Shared event policy; loaders without a session manager retain normal dispatch. */
public final class SessionIsolation {
    private static final Logger LOG = LoggerFactory.getLogger(SessionIsolation.class);
    private static final AtomicBoolean POLICY_FAILURE_LOGGED = new AtomicBoolean();
    private static volatile Hooks hooks = new Hooks(() -> false, connection -> true);

    private SessionIsolation() {
    }

    /** Installs both thread-safe manager callbacks together, including for Netty readers. */
    public static void install(BooleanSupplier isBackground, Predicate<Connection> isForeground) {
        hooks = new Hooks(Objects.requireNonNull(isBackground, "isBackground"),
                Objects.requireNonNull(isForeground, "isForeground"));
    }

    public static boolean isBackgroundContext() {
        Hooks current = hooks;
        try {
            return current.isBackground().getAsBoolean();
        } catch (Throwable failure) {
            logPolicyFailure(failure);
            return true;
        }
    }

    public static boolean allows(Event event) {
        Hooks current = hooks;
        try {
            if (current.isBackground().getAsBoolean()) {
                return false;
            }
            if (event instanceof PacketEvent packetEvent) {
                Connection connection = packetEvent.getConnection();
                return connection == null || current.isForeground().test(connection);
            }
            return true;
        } catch (Throwable failure) {
            logPolicyFailure(failure);
            return false;
        }
    }

    private static void logPolicyFailure(Throwable failure) {
        if (POLICY_FAILURE_LOGGED.compareAndSet(false, true)) {
            // Hook messages/stack traces can contain account or server details.
            LOG.error("Session isolation policy failed ({}); suppressing affected events. Further policy failures are not logged.",
                    failure.getClass().getName());
        }
    }

    /** Must run on the client thread before replacing the old foreground binding. */
    public static void resetForegroundModules() {
        resetForegroundModules(false);
    }

    /** Release old-player state, bind a ready account, then recreate ordinary module state there. */
    public static void rebindForegroundModules(Runnable bindAccount) {
        boolean wasBatchApplying = Module.batchApplying;
        Module.batchApplying = true;
        try {
            List<Module> restore = resetForegroundModules(true);
            bindAccount.run();
            for (Module module : restore) {
                try { module.enable(); }
                catch (RuntimeException failure) {
                    PresetManager.invalidateActive();
                    LOG.error("Could not restore module {} after account switch ({})", module.getName(), failure.getClass().getName());
                }
            }
        } catch (RuntimeException failure) {
            PresetManager.invalidateActive();
            throw failure;
        } finally {
            Module.batchApplying = wasBatchApplying;
        }
    }

    private static List<Module> resetForegroundModules(boolean preserveChoices) {
        List<Module> restore = new ArrayList<>();
        if (!Modules.initialized()) {
            return restore;
        }
        boolean wasBatchApplying = Module.batchApplying;
        boolean changed = false;
        Module.batchApplying = true;
        try {
            for (Module module : List.copyOf(Modules.get().getAll())) {
                if (!module.isEnabled()) {
                    continue;
                }
                if (module instanceof mc.basalt.client.system.modules.ai.AIPlayer players && players.hasAccountSessions()) continue;
                changed = true;
                try {
                    // disable() clears enabled state and subscriptions before onDisable().
                    module.disable();
                    if (preserveChoices && !(module instanceof mc.basalt.client.system.modules.ai.AIControl)
                            && !(module instanceof mc.basalt.client.system.modules.ai.AIPlayer)) restore.add(module);
                } catch (Throwable failure) {
                    if (preserveChoices) PresetManager.invalidateActive();
                    LOG.error("Failed to clean up module {} during session switch ({})",
                            module.getName(), failure.getClass().getName());
                }
            }
        } finally {
            try {
                if (changed && !preserveChoices) {
                    PresetManager.invalidateActive();
                }
            } finally {
                Module.batchApplying = wasBatchApplying;
            }
        }
        return restore;
    }

    private record Hooks(BooleanSupplier isBackground, Predicate<Connection> isForeground) {
    }
}
