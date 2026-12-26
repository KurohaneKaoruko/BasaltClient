package mc.basalt.client.system.modules.movement;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.ModeSetting;
import net.minecraft.client.KeyMapping;

/** Guarded directional walking that only restores key states it still owns. */
public class AutoWalk extends Module {
    private final ModeSetting direction = new ModeSetting("方向", "前进", "前进", "后退", "左移", "右移");
    private final BooleanSetting waitForChunks = new BooleanSetting("仅在已加载区块中移动", true);

    private boolean inputOwned;
    private boolean savedUp;
    private boolean savedDown;
    private boolean savedLeft;
    private boolean savedRight;
    private boolean lastUp;
    private boolean lastDown;
    private boolean lastLeft;
    private boolean lastRight;
    private Object ownedPlayer;
    private Object ownedLevel;

    public AutoWalk() {
        super("AutoWalk", "自动行走", "在安全条件下按指定方向持续行走，手动输入或 AI 接管时释放按键。", Category.Movement);
        addSetting(direction);
        addSetting(waitForChunks);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        releaseOwnedInput();
        ownedPlayer = null;
        ownedLevel = null;
    }

    @Override
    public void onDisable() {
        releaseOwnedInput();
        ownedPlayer = null;
        ownedLevel = null;
        super.onDisable();
    }

    @EventHandler(priority = 100)
    public void onTick(TickEvent.Pre event) {
        if (AIControl.isMouseDetached()) {
            releaseOwnedInput();
            disable();
            return;
        }

        if (!AutoWalkPolicy.mayControl(mc.player != null, mc.level != null, mc.screen != null,
                mc.player != null && mc.player.isAlive(), mc.player != null && mc.player.isSpectator(), false)) {
            releaseOwnedInput();
            return;
        }

        if (ownedPlayer != mc.player || ownedLevel != mc.level) {
            releaseOwnedInput();
            ownedPlayer = mc.player;
            ownedLevel = mc.level;
        }

        if (!inputOwned && !captureInput()) {
            return;
        }
        if (inputChangedExternally()) {
            releaseOwnedInput();
            disable();
            return;
        }

        AutoWalkPolicy.Movement movement = AutoWalkPolicy.movement(direction.get());
        if (waitForChunks.get() && !hasLoadedDestination(movement)) {
            releaseOwnedInput();
            return;
        }
        setOwnedKeys(movement);
    }

    private boolean captureInput() {
        if (mc.options == null || anyManualMovementDown()) {
            return false;
        }
        savedUp = mc.options.keyUp.isDown();
        savedDown = mc.options.keyDown.isDown();
        savedLeft = mc.options.keyLeft.isDown();
        savedRight = mc.options.keyRight.isDown();
        lastUp = savedUp;
        lastDown = savedDown;
        lastLeft = savedLeft;
        lastRight = savedRight;
        inputOwned = true;
        return true;
    }

    private boolean anyManualMovementDown() {
        return mc.options.keyUp.isDown() || mc.options.keyDown.isDown()
                || mc.options.keyLeft.isDown() || mc.options.keyRight.isDown()
                || mc.options.keyJump.isDown() || mc.options.keyShift.isDown();
    }

    private boolean inputChangedExternally() {
        return mc.options.keyUp.isDown() != lastUp || mc.options.keyDown.isDown() != lastDown
                || mc.options.keyLeft.isDown() != lastLeft || mc.options.keyRight.isDown() != lastRight;
    }

    private void setOwnedKeys(AutoWalkPolicy.Movement movement) {
        lastUp = movement.forward() > 0;
        lastDown = movement.forward() < 0;
        lastLeft = movement.strafe() < 0;
        lastRight = movement.strafe() > 0;
        mc.options.keyUp.setDown(lastUp);
        mc.options.keyDown.setDown(lastDown);
        mc.options.keyLeft.setDown(lastLeft);
        mc.options.keyRight.setDown(lastRight);
    }

    private void releaseOwnedInput() {
        if (!inputOwned || mc.options == null) {
            inputOwned = false;
            return;
        }
        restoreIfOwned(mc.options.keyUp, lastUp, savedUp);
        restoreIfOwned(mc.options.keyDown, lastDown, savedDown);
        restoreIfOwned(mc.options.keyLeft, lastLeft, savedLeft);
        restoreIfOwned(mc.options.keyRight, lastRight, savedRight);
        inputOwned = false;
    }

    private static void restoreIfOwned(KeyMapping key, boolean ownedValue, boolean previousValue) {
        if (key.isDown() == ownedValue) {
            key.setDown(previousValue);
        }
    }

    private boolean hasLoadedDestination(AutoWalkPolicy.Movement movement) {
        double yaw = Math.toRadians(mc.player.getYRot());
        double dx = -Math.sin(yaw) * movement.forward() + Math.cos(yaw) * movement.strafe();
        double dz = Math.cos(yaw) * movement.forward() + Math.sin(yaw) * movement.strafe();
        int chunkX = (int) Math.floor((mc.player.getX() + dx * 2.0) / 16.0);
        int chunkZ = (int) Math.floor((mc.player.getZ() + dz * 2.0) / 16.0);
        return mc.level.getChunkSource().getChunk(chunkX, chunkZ, false) != null;
    }
}
