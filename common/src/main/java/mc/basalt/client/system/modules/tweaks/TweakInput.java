package mc.basalt.client.system.modules.tweaks;

import com.mojang.blaze3d.platform.InputConstants;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

public final class TweakInput {
    private static final Minecraft MC = Minecraft.getInstance();
    private static final Map<String, Boolean> KEYS = new HashMap<>();
    private static final Map<String, Integer> CLOCKS = new HashMap<>();
    private static boolean forcedUse;
    private static boolean locking;
    private static boolean camera;
    private static boolean releasedCursor;
    private static float yaw, pitch, cameraYaw, cameraPitch;
    private static boolean previousUp, previousDown, previousLeft, previousRight;
    private static boolean lastForward = true, lastLeft = true;
    private static float oldFlyingSpeed = -1;

    private TweakInput() { }

    public static void register(Consumer<Module> add) {
        simple(add, "HoldAttack", "持续挖掘", "持续按住攻击，菜单打开时暂停。", "Holds attack while enabled, pausing in screens.");
        simple(add, "HoldUse", "持续使用", "持续按住使用，关闭时恢复真实按键。", "Holds use; restores physical key state when disabled.");
        periodic(add, "PeriodicAttack", "周期攻击", false);
        periodic(add, "PeriodicUse", "周期使用", false);
        periodic(add, "PeriodicHoldAttack", "周期长按攻击", true);
        periodic(add, "PeriodicHoldUse", "周期长按使用", true);
        add.accept(new TweakModule("FastLeftClick", "快速左键", "按住攻击键时增加点击次数，可排除耐久工具。", "Repeats attack clicks while held; optionally excludes damageable tools.", Category.Player)
                .number("每刻点击 / Count", 10, 1, 64, 1).bool("允许工具 / Allow tools", false));
        add.accept(new TweakModule("FastRightClick", "快速右键", "按住使用键增加原版交互次数，可配置物品名单。", "Repeats normal use interactions while held, with an item filter.", Category.Player)
                .number("每刻点击 / Count", 4, 1, 64, 1).mode("名单模式 / Filter", "Blacklist", "None", "Blacklist", "Whitelist")
                .text("物品名单 / Items", "minecraft:firework_rocket,minecraft:ender_pearl"));
        add.accept(new TweakModule("PermanentSneak", "持续潜行", "持续潜行，关闭后恢复实际按键。", "Keeps sneaking without holding the key.", Category.Movement)
                .bool("界面中潜行 / In screens", false));
        add.accept(new TweakModule("MovementKeysLast", "相反方向后按优先", "同时按相反移动键时采用最后按下的方向。", "Uses the most recently pressed direction when opposite movement keys are held.", Category.Movement));
        add.accept(new TweakModule("AimLock", "锁定视角", "保持开启时的偏航和俯仰。", "Locks yaw and pitch to the angle when enabled.", Category.Render));
        add.accept(new TweakModule("SnapAim", "视角角度吸附", "将偏航或俯仰吸附到可配置的角度步长。", "Snaps yaw/pitch to configurable angular increments.", Category.Render)
                .mode("轴向 / Axes", "Yaw", "Yaw", "Pitch", "Both")
                .number("水平步长 / Yaw step", 45, 0.1, 360, 0.1).number("俯仰步长 / Pitch step", 12.5, 0.1, 90, 0.1)
                .bool("仅接近时吸附 / Near only", true).number("吸附范围 / Threshold", 5, 0.1, 90, 0.1)
                .bool("锁定吸附角度 / Lock snapped", false));
        add.accept(new TweakModule("ElytraCamera", "鞘翅独立视角", "滑翔时只转动镜头，飞行方向保持玩家朝向。", "Turns the camera independently of the player's direction while gliding.", Category.Render));
        add.accept(new TweakModule("CreativeFly", "创造飞行调节", "只调节已获准的创造飞行速度和松键减速。", "Adjusts speed and deceleration of already permitted creative flight.", Category.Movement)
                .number("飞行速度 / Speed", 0.064, 0.005, 4, 0.001).number("减速系数 / Deceleration", 0.4, 0, 1, 0.01)
                .key("预设一 / Preset 1", -1).key("预设二 / Preset 2", -1).key("预设三 / Preset 3", -1).key("预设四 / Preset 4", -1));
        add.accept(new TweakModule("BlockReachOverride", "方块交互距离", "分别设置方块交互距离；多人服务器上只允许缩短原版距离。", "Sets block interaction range; multiplayer can only reduce the vanilla range.", Category.Player)
                .number("距离 / Distance", 4.5, 0.5, 32, 0.1));
        add.accept(new TweakModule("EntityReachOverride", "实体交互距离", "分别设置实体交互距离；多人服务器上只允许缩短原版距离。", "Sets entity interaction range; multiplayer can only reduce the vanilla range.", Category.Player)
                .number("距离 / Distance", 3, 0.5, 32, 0.1));
        simple(add, "DisableDoubleTapSprint", "禁用双击疾跑", "保留疾跑键，禁止双击前进触发疾跑。", "Disables double-tap sprint while preserving the sprint key.");
        simple(add, "DisableWallUnsprint", "碰墙保持疾跑", "碰墙后继续尝试疾跑。", "Keeps sprint requested while colliding with a wall.");
        simple(add, "DisableSlimeSlowdown", "史莱姆块不减速", "抑制客户端史莱姆块落地水平减速。", "Disables the client slime-block horizontal slowdown.");
        simple(add, "Sneak1152", "旧版潜行手感", "潜行时保留旧版边缘行走判定。", "Uses the older edge-walking sneak behavior.");
        add.accept(new TweakModule("CursorToggle", "释放鼠标", "启用时释放游戏鼠标，关闭时重新捕获。", "Releases the game cursor while enabled.", Category.Misc));
    }

    private static void simple(Consumer<Module> add, String name, String zh, String desc, String en) {
        add.accept(new TweakModule(name, zh, desc, en, Category.Player));
    }

    private static void periodic(Consumer<Module> add, String name, String zh, boolean hold) {
        TweakModule module = new TweakModule(name, zh, "按设置间隔执行，切换世界与打开菜单时重新计时。",
                "Runs at a configurable tick interval; resets in menus and on world changes.", Category.Player)
                .number("间隔刻 / Interval", 20, 1, 72000, 1);
        if (hold) module.number("持续刻 / Duration", 20, 1, 72000, 1);
        add.accept(module);
    }

    public static boolean heldKey(int key) {
        return key >= 0 && InputConstants.isKeyDown(MC.getWindow().getWindow(), key);
    }

    public static double reach(String module, double vanilla) {
        if (!TweakModule.enabled(module)) return vanilla;
        double requested = TweakModule.number(module, "Distance");
        return MC.getSingleplayerServer() != null ? requested : Math.min(vanilla, requested);
    }

    public static boolean pressed(String module, String setting) {
        String id = module + ":" + setting;
        boolean down = TweakModule.enabled(module) && heldKey(TweakModule.integer(module, setting));
        boolean previous = KEYS.getOrDefault(id, false);
        KEYS.put(id, down);
        return down && !previous;
    }

    public static void reset() {
        releaseUse();
        restoreFlight();
        locking = camera = false;
        KEYS.clear();
        CLOCKS.clear();
    }

    public static void tick() {
        if (!TweakRuntime.active()) {
            releaseUse();
            CLOCKS.clear();
            locking = camera = false;
            restoreFlight();
            return;
        }
        for (String name : new String[]{"PeriodicAttack", "PeriodicUse", "PeriodicHoldAttack", "PeriodicHoldUse"}) {
            if (TweakModule.enabled(name)) CLOCKS.merge(name, 1, Integer::sum);
            else CLOCKS.remove(name);
        }
        boolean use = TweakModule.enabled("HoldUse") || holding("PeriodicHoldUse");
        if (use) { MC.options.keyUse.setDown(true); forcedUse = true; }
        else releaseUse();
        boolean lock = TweakModule.enabled("AimLock") || TweakModule.enabled("SnapAim") && TweakModule.bool("SnapAim", "Lock snapped");
        if (lock && !locking) {
            yaw = MC.player.getYRot(); pitch = MC.player.getXRot();
            if (TweakModule.enabled("SnapAim")) { yaw = snap(yaw, "Yaw"); pitch = snap(pitch, "Pitch"); }
        }
        locking = lock;
        if (locking) { MC.player.setYRot(yaw); MC.player.setXRot(pitch); }
        boolean independent = TweakModule.enabled("ElytraCamera") && MC.player.isFallFlying();
        if (independent && !camera) { cameraYaw = MC.player.getYRot(); cameraPitch = MC.player.getXRot(); }
        camera = independent;
        flight();
        if (TweakModule.enabled("DisableWallUnsprint") && MC.player.horizontalCollision
                && MC.player.input.forwardImpulse > 0 && MC.player.getFoodData().getFoodLevel() > 6) MC.player.setSprinting(true);
        if (TweakModule.enabled("CursorToggle")) {
            if (MC.mouseHandler.isMouseGrabbed()) { MC.mouseHandler.releaseMouse(); releasedCursor = true; }
        } else if (releasedCursor) {
            MC.mouseHandler.grabMouse(); releasedCursor = false;
        }
    }

    private static void releaseUse() {
        if (forcedUse) MC.options.keyUse.setDown(physical(MC.options.keyUse));
        forcedUse = false;
    }

    private static boolean physical(KeyMapping mapping) {
        if (MC.screen != null || !MC.isWindowActive()) return false;
        var key = InputConstants.getKey(mapping.saveString());
        if (key.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(MC.getWindow().getWindow(), key.getValue()) == GLFW.GLFW_PRESS;
        }
        return key.getType() == InputConstants.Type.KEYSYM && heldKey(key.getValue());
    }

    private static boolean holding(String name) {
        if (!TweakModule.enabled(name)) return false;
        int period = TweakModule.integer(name, "Interval") + TweakModule.integer(name, "Duration");
        return Math.floorMod(CLOCKS.getOrDefault(name, 1) - 1, Math.max(1, period)) < TweakModule.integer(name, "Duration");
    }

    private static boolean due(String name) {
        return TweakModule.enabled(name) && Math.floorMod(CLOCKS.getOrDefault(name, 1) - 1,
                Math.max(1, TweakModule.integer(name, "Interval"))) == 0;
    }

    public static boolean attackHeld(boolean original) {
        return original || TweakRuntime.active() && (TweakModule.enabled("HoldAttack") || holding("PeriodicHoldAttack"));
    }

    public static int attacks() {
        if (!TweakRuntime.active() || MC.player.isUsingItem()) return 0;
        if (due("PeriodicAttack")) return 1;
        if (TweakModule.enabled("FastLeftClick") && MC.options.keyAttack.isDown()
                && (TweakModule.bool("FastLeftClick", "Allow tools") || !MC.player.getMainHandItem().isDamageableItem())) {
            return TweakModule.integer("FastLeftClick", "Count");
        }
        return 0;
    }

    public static int uses() {
        if (!TweakRuntime.active() || MC.player.isUsingItem()) return 0;
        if (due("PeriodicUse")) return 1;
        if (TweakModule.enabled("FastRightClick") && MC.options.keyUse.isDown()
                && TweakFilters.allows(TweakModule.string("FastRightClick", "Filter"), TweakModule.string("FastRightClick", "Items"),
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(MC.player.getMainHandItem().getItem()).toString())) {
            return TweakModule.integer("FastRightClick", "Count");
        }
        if (TweakModule.enabled("HoldUse") || holding("PeriodicHoldUse")) return 1;
        return 0;
    }

    public static void movement(Input input, boolean slow, float multiplier) {
        if (TweakModule.enabled("PermanentSneak") && TweakModule.bool("PermanentSneak", "In screens") && MC.player != null && MC.level != null
                && MC.screen != null && !mc.basalt.client.session.SessionIsolation.isBackgroundContext()) input.shiftKeyDown = true;
        if (!TweakRuntime.active()) return;
        if (TweakModule.enabled("MovementKeysLast")) {
            boolean up = MC.options.keyUp.isDown(), down = MC.options.keyDown.isDown();
            boolean left = MC.options.keyLeft.isDown(), right = MC.options.keyRight.isDown();
            if (up && !previousUp) lastForward = true;
            if (down && !previousDown) lastForward = false;
            if (left && !previousLeft) lastLeft = true;
            if (right && !previousRight) lastLeft = false;
            float scale = slow ? multiplier : 1;
            if (up && down) input.forwardImpulse = (lastForward ? 1 : -1) * scale;
            if (left && right) input.leftImpulse = (lastLeft ? 1 : -1) * scale;
            previousUp = up; previousDown = down; previousLeft = left; previousRight = right;
        }
        if (TweakModule.enabled("PermanentSneak")) input.shiftKeyDown = true;
    }

    public static boolean turn(Entity entity, double dx, double dy) {
        if (entity != MC.player || !TweakRuntime.active()) return false;
        if (camera) { cameraYaw += (float) (dx * 0.15); cameraPitch = Mth.clamp(cameraPitch + (float) (dy * 0.15), -90, 90); return true; }
        if (locking) return true;
        if (!TweakModule.enabled("SnapAim")) { KEYS.remove("snap-active"); return false; }
        float nextYaw = (float) (entity.getYRot() + dx * 0.15);
        float nextPitch = Mth.clamp((float) (entity.getXRot() + dy * 0.15), -90, 90);
        // Preserve the unsnapped accumulator so small mouse deltas can cross a step.
        if (!KEYS.getOrDefault("snap-active", false)) { yaw = entity.getYRot(); pitch = entity.getXRot(); }
        yaw += (float) (dx * 0.15); pitch = Mth.clamp(pitch + (float) (dy * 0.15), -90, 90);
        KEYS.put("snap-active", true);
        entity.setYRot(snap(yaw, "Yaw")); entity.setXRot(Mth.clamp(snap(pitch, "Pitch"), -90, 90));
        return true;
    }

    public static float snap(float angle, String axis) {
        String axes = TweakModule.string("SnapAim", "Axes");
        if (!axes.equals("Both") && !axes.equals(axis)) return angle;
        double step = Math.max(0.1, TweakModule.number("SnapAim", axis + " step"));
        float snapped = (float) (Math.round(angle / step) * step);
        return !TweakModule.bool("SnapAim", "Near only") || Math.abs(snapped - angle) <= TweakModule.number("SnapAim", "Threshold") ? snapped : angle;
    }

    public static boolean cameraActive() { return camera && TweakRuntime.active(); }
    public static float cameraYaw() { return cameraYaw; }
    public static float cameraPitch() { return cameraPitch; }

    private static void flight() {
        if (!TweakModule.enabled("CreativeFly") || !MC.player.getAbilities().flying) { restoreFlight(); return; }
        if (oldFlyingSpeed < 0) oldFlyingSpeed = MC.player.getAbilities().getFlyingSpeed();
        double[] presets = {0.01, 0.064, 0.128, 0.32};
        for (int i = 0; i < 4; i++) {
            if (!pressed("CreativeFly", "Preset " + (i + 1))) continue;
            Module module = mc.basalt.client.system.modules.Modules.get().getByName("CreativeFly");
            for (var setting : module.getSettings()) {
                if (setting instanceof mc.basalt.client.system.settings.DoubleSetting number && setting.getName().endsWith(" / Speed")) number.set(presets[i]);
            }
        }
        MC.player.getAbilities().setFlyingSpeed((float) TweakModule.number("CreativeFly", "Speed"));
        if (MC.player.input.forwardImpulse == 0 && MC.player.input.leftImpulse == 0) {
            double factor = TweakModule.number("CreativeFly", "Deceleration");
            var motion = MC.player.getDeltaMovement();
            MC.player.setDeltaMovement(motion.x * factor, motion.y, motion.z * factor);
        }
    }

    private static void restoreFlight() {
        if (oldFlyingSpeed >= 0 && MC.player != null) MC.player.getAbilities().setFlyingSpeed(oldFlyingSpeed);
        oldFlyingSpeed = -1;
    }
}
