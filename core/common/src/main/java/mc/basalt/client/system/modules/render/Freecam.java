package mc.basalt.client.system.modules.render;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.utils.FreecamMovement;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;

public class Freecam extends Module {
    // MouseHandler applies sensitivity and inversion, then Entity.turn converts both axes to degrees.
    private static final float TURN_SCALE = 0.15f;

    private final DoubleSetting speed = new DoubleSetting("速度", 1.0, 0.1, 5.0, 0.1);
    private final ModeSetting controls = new ModeSetting("移动按键", "自动兼容", "自动兼容", "原版按键", "独立按键");
    private final ModeSetting movement = new ModeSetting("移动方向", "水平移动", "水平移动", "视线方向");
    private final BooleanSetting freezeBody = new BooleanSetting("冻结身体", true);

    private LocalPlayer frozenPlayer;
    private Input savedInput;
    private Input freezeInput;
    private Vec3 frozenPosition;
    private boolean savedNoGravity;
    private LocalPlayer cameraPlayer;
    private Object cameraLevel;
    private boolean baritoneMining;

    private static volatile boolean baritoneProbeResolved;
    private static Method baritoneProvider;
    private static Method primaryBaritone;
    private static Method mineProcess;
    private static Method mineActive;

    public Freecam() {
        super("Freecam", "自由视角", "相机脱离身体自由移动。", Category.Render);
        addSetting(speed);
        addSetting(controls);
        addSetting(movement);
        addSetting(freezeBody);
    }

    @Override
    public void onEnable() {
        super.onEnable();
        baritoneMining = false;
        if (mc.player != null && mc.level != null) initializeCamera();
    }

    private void initializeCamera() {
        cameraPlayer = mc.player;
        cameraLevel = mc.level;
        BasaltClient.FREECAM_X = mc.player.getX();
        BasaltClient.FREECAM_Y = mc.player.getEyeY();
        BasaltClient.FREECAM_Z = mc.player.getZ();
        BasaltClient.FREECAM_PREVIOUS_X = BasaltClient.FREECAM_X;
        BasaltClient.FREECAM_PREVIOUS_Y = BasaltClient.FREECAM_Y;
        BasaltClient.FREECAM_PREVIOUS_Z = BasaltClient.FREECAM_Z;
        BasaltClient.FREECAM_YAW = mc.player.getYRot();
        BasaltClient.FREECAM_PITCH = mc.player.getXRot();
        BasaltClient.FREECAM_ENABLED = true;
    }

    @Override
    public void onDisable() {
        resetRuntimeState();
        super.onDisable();
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.level == null) {
            resetRuntimeState();
            return;
        }
        try {
            if (!BasaltClient.FREECAM_ENABLED || cameraPlayer != mc.player || cameraLevel != mc.level) {
                releaseBody();
                initializeCamera();
            } else {
                BasaltClient.FREECAM_PREVIOUS_X = BasaltClient.FREECAM_X;
                BasaltClient.FREECAM_PREVIOUS_Y = BasaltClient.FREECAM_Y;
                BasaltClient.FREECAM_PREVIOUS_Z = BasaltClient.FREECAM_Z;
            }

            baritoneMining = isBaritoneMining();
            if (freezeBody.get() && !baritoneMining) {
                freezeBody(mc.player);
            } else {
                releaseBody();
            }

            boolean dedicatedKeys = controls.get().equals("独立按键")
                    || controls.get().equals("自动兼容") && baritoneMining;
            double forward = 0;
            double strafe = FreecamMovement.leftImpulse(
                    (dedicatedKeys ? BasaltClient.FREECAM_LEFT_KEY : mc.options.keyLeft).isDown(),
                    (dedicatedKeys ? BasaltClient.FREECAM_RIGHT_KEY : mc.options.keyRight).isDown());
            double vertical = 0;
            if (dedicatedKeys) {
                if (BasaltClient.FREECAM_FORWARD_KEY.isDown()) forward++;
                if (BasaltClient.FREECAM_BACK_KEY.isDown()) forward--;
                if (BasaltClient.FREECAM_UP_KEY.isDown()) vertical++;
                if (BasaltClient.FREECAM_DOWN_KEY.isDown()) vertical--;
            } else {
                if (mc.options.keyUp.isDown()) forward++;
                if (mc.options.keyDown.isDown()) forward--;
                if (mc.options.keyJump.isDown()) vertical++;
                if (mc.options.keyShift.isDown()) vertical--;
            }

            Vec3 offset = FreecamMovement.offset(forward, strafe, vertical,
                    BasaltClient.FREECAM_YAW, BasaltClient.FREECAM_PITCH,
                    movement.get().equals("视线方向"), speed.get());
            BasaltClient.FREECAM_X += offset.x;
            BasaltClient.FREECAM_Y += offset.y;
            BasaltClient.FREECAM_Z += offset.z;
        } catch (RuntimeException | Error failure) {
            resetRuntimeState();
            throw failure;
        }
    }

    @EventHandler
    public void onTickPost(TickEvent.Post event) {
        if (frozenPlayer == null) return;
        try {
            baritoneMining = isBaritoneMining();
            if (!isEnabled() || mc.player != frozenPlayer || mc.level == null || mc.level != cameraLevel
                    || !freezeBody.get() || baritoneMining) {
                releaseBody();
                return;
            }
            frozenPlayer.setPos(frozenPosition);
            frozenPlayer.setDeltaMovement(0, 0, 0);
        } catch (RuntimeException | Error failure) {
            resetRuntimeState();
            throw failure;
        }
    }

    private void resetRuntimeState() {
        releaseBody();
        BasaltClient.FREECAM_ENABLED = false;
        cameraPlayer = null;
        cameraLevel = null;
        baritoneMining = false;
    }

    private void freezeBody(LocalPlayer player) {
        if (frozenPlayer != player) {
            releaseBody();
            frozenPlayer = player;
            savedInput = player.input;
            freezeInput = new Input();
            frozenPosition = player.position();
            savedNoGravity = player.isNoGravity();
        } else if (player.input != freezeInput) {
            // Keep another module's latest input instance so disabling Freecam returns control cleanly.
            if (player.input != null) savedInput = player.input;
        }
        player.input = freezeInput;
        player.setNoGravity(true);
        player.setDeltaMovement(0, 0, 0);
    }

    private void releaseBody() {
        if (frozenPlayer != null && frozenPlayer.input == freezeInput) {
            frozenPlayer.input = savedInput;
        }
        if (frozenPlayer != null) {
            frozenPlayer.setNoGravity(savedNoGravity);
        }
        frozenPlayer = null;
        savedInput = null;
        freezeInput = null;
        frozenPosition = null;
        savedNoGravity = false;
    }

    /** MouseHandler normally turns the player; freecam turns only its detached camera. */
    public static boolean turnCamera(double yawDelta, double pitchDelta) {
        if (!BasaltClient.FREECAM_ENABLED) return false;
        BasaltClient.FREECAM_YAW += (float) yawDelta * TURN_SCALE;
        BasaltClient.FREECAM_PITCH = Mth.clamp(
                BasaltClient.FREECAM_PITCH + (float) pitchDelta * TURN_SCALE, -90.0f, 90.0f);
        return true;
    }

    private static boolean isBaritoneMining() {
        resolveBaritoneMethods();
        if (baritoneProvider == null) return false;
        try {
            Object provider = baritoneProvider.invoke(null);
            Object baritone = primaryBaritone.invoke(provider);
            Object process = mineProcess.invoke(baritone);
            return Boolean.TRUE.equals(mineActive.invoke(process));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            return false;
        }
    }

    private static void resolveBaritoneMethods() {
        if (baritoneProbeResolved) return;
        synchronized (Freecam.class) {
            if (baritoneProbeResolved) return;
            try {
                ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
                Class<?> api;
                try {
                    api = Class.forName("baritone.api.BaritoneAPI", false, contextLoader);
                } catch (ClassNotFoundException missingFromContext) {
                    api = Class.forName("baritone.api.BaritoneAPI", false, Freecam.class.getClassLoader());
                }
                baritoneProvider = api.getMethod("getProvider");
                primaryBaritone = baritoneProvider.getReturnType().getMethod("getPrimaryBaritone");
                mineProcess = primaryBaritone.getReturnType().getMethod("getMineProcess");
                mineActive = mineProcess.getReturnType().getMethod("isActive");
            } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
                baritoneProvider = null;
            } finally {
                baritoneProbeResolved = true;
            }
        }
    }
}
