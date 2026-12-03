package mc.basalt.client.system.modules.player;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.gui.screens.DeathScreen;

public class AutoRespawn extends Module {
    private static final double MAX_DELAY_SECONDS = 10.0;

    private final DoubleSetting delay = new DoubleSetting("重生延迟（秒）", 0.0, 0.0, MAX_DELAY_SECONDS, 0.5);
    private final BooleanSetting singleplayerOnly = new BooleanSetting("仅单人世界", false);

    private LocalPlayer trackedPlayer;
    private ClientLevel trackedLevel;
    private int ticksSinceDeathScreen;
    private boolean respawnRequested;
    private boolean waitForDeathScreenClose;

    public AutoRespawn() {
        super("AutoRespawn", "自动重生", "死亡后自动点击重生按钮。", Category.Player);
        addSetting(delay);
        addSetting(singleplayerOnly);
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (mc == null) {
            resetTracking();
            return;
        }

        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        boolean changedWorldOrPlayer = trackedPlayer != player || trackedLevel != level;
        boolean hadWorld = trackedPlayer != null && trackedLevel != null;
        if (changedWorldOrPlayer && hadWorld) {
            waitForDeathScreenClose = true;
        }
        trackedPlayer = player;
        trackedLevel = level;

        boolean deathScreen = mc.screen instanceof DeathScreen;
        if (waitForDeathScreenClose && !deathScreen) {
            waitForDeathScreenClose = false;
        }

        boolean initialized = player != null && level != null && mc.gameMode != null && mc.getConnection() != null;
        boolean singleplayer = !singleplayerOnly.get() || initialized && mc.hasSingleplayerServer();
        if (changedWorldOrPlayer || !canRespawn(initialized, player != null && player.isDeadOrDying(),
                deathScreen, singleplayerOnly.get(), singleplayer, waitForDeathScreenClose)) {
            ticksSinceDeathScreen = 0;
            respawnRequested = false;
            return;
        }

        if (respawnRequested) {
            return;
        }

        if (ticksSinceDeathScreen < delayTicks(delay.get())) {
            ticksSinceDeathScreen++;
            return;
        }

        respawnRequested = true;
        player.respawn();
    }

    @Override
    public void onDisable() {
        resetTracking();
    }

    static boolean canRespawn(boolean initialized, boolean deadOrDying, boolean deathScreen,
                              boolean singleplayerOnly, boolean singleplayer, boolean waitForDeathScreenClose) {
        return initialized && deadOrDying && deathScreen && (!singleplayerOnly || singleplayer)
                && !waitForDeathScreenClose;
    }

    static int delayTicks(double seconds) {
        double boundedSeconds = Math.min(MAX_DELAY_SECONDS, Math.max(0.0, seconds));
        return (int) Math.ceil(boundedSeconds * 20.0);
    }

    private void resetTracking() {
        trackedPlayer = null;
        trackedLevel = null;
        ticksSinceDeathScreen = 0;
        respawnRequested = false;
        waitForDeathScreenClose = false;
    }
}
