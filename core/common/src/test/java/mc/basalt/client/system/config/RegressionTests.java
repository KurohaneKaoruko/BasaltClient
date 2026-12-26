package mc.basalt.client.system.config;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import mc.basalt.client.BasaltClient;
import mc.basalt.client.event.Event;
import mc.basalt.client.event.EventBus;
import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.KeyEvent;
import mc.basalt.client.event.events.MouseEvent;
import mc.basalt.client.platform.Platform;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.KeybindSetting;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.ui.hud.HudElement;
import mc.basalt.client.ui.hud.HudManager;
import mc.basalt.client.ui.hud.elements.InfoElement;
import mc.basalt.client.ui.theme.ThemeManager;
import mc.basalt.client.ui.widget.ClickGuiLayout;
import mc.basalt.client.utils.ScaffoldPlacement;
import mc.basalt.client.utils.HotbarSelection;
import mc.basalt.client.utils.InventoryActions;
import mc.basalt.client.utils.FreecamMovement;
import mc.basalt.client.system.modules.player.AutoMine;
import mc.basalt.client.system.modules.movement.Scaffold;
import mc.basalt.client.utils.TreeHarvest;
import mc.basalt.client.system.modules.render.XRay;
import mc.basalt.client.utils.AddonOres;
import mc.basalt.client.system.modules.render.Freecam;
import mc.basalt.client.system.modules.render.FluidVisionPolicy;
import mc.basalt.client.system.modules.world.AutoFishPolicy;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.Tool;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** 无游戏窗口、无额外测试依赖的共享回归检查，由两个加载器的 check 任务执行。 */
public final class RegressionTests {
    private static int checks;

    public static void main(String[] args) throws Exception {
        settings();
        AccountVaultTests.main(args);
        mc.basalt.client.ui.renderer.IndependentUiTests.main(args);
        theme();
        events();
        hud();
        layout();
        scaffold();
        UtilityModulePolicyTests.main(args);
        mc.basalt.client.system.modules.misc.InvincibilityPolicyTests.main(args);
        hotbarSelection();
        inventorySelection();
        freecamMovement();
        fluidVision();
        autoFishHandSelection();
        mc.basalt.client.system.modules.player.AutoEatTests.main(args);
        mc.basalt.client.system.modules.world.AutoReplantPolicyTests.main(args);
        mc.basalt.client.system.modules.player.AutoRespawnTests.main(args);
        mc.basalt.client.system.modules.player.AutoMendPolicyTests.main(args);
        mc.basalt.client.system.modules.movement.ReverseStepPolicyTests.main(args);
        mc.basalt.client.system.modules.render.HoleESPPolicyTests.main(args);
        mc.basalt.client.system.modules.render.XRayPolicyTests.main(args);
        mc.basalt.client.system.modules.ai.AIControlPolicyTests.main(args);
        mc.basalt.client.system.modules.combat.KillauraTests.main(args);
        mc.basalt.client.system.modules.ai.AIScriptTests.main(args);
        mc.basalt.client.system.modules.ai.AIMiningTests.main(args);
        mc.basalt.client.system.modules.ai.AIControlServerTests.main(args);
        Path directory = Files.createTempDirectory("basalt-regression-");
        try {
            files(directory);
            modulesAndPresets(directory);
            FeatureFoundationTests.main(args);
            mc.basalt.client.worlddownload.WorldDownloadTests.main(args);
        } finally {
            try (var files = Files.walk(directory)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            }
        }
        check(!AutoMine.isOre(Blocks.CALCITE.defaultBlockState()) && !XRay.isOre(Blocks.CALCITE), "Addon mapping absent by default");
        AddonOres.register(id -> id.equals(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(Blocks.CALCITE)));
        check(AutoMine.isOre(Blocks.CALCITE.defaultBlockState()) && XRay.isOre(Blocks.CALCITE), "AutoMine and both XRay modes share addon ores");
        System.out.println("Basalt regression checks passed: " + checks);
    }

    private static void settings() throws Exception {
        AtomicInteger changes = new AtomicInteger();
        BooleanSetting bool = new BooleanSetting("flag", false, null, value -> changes.incrementAndGet());
        AtomicInteger observed = new AtomicInteger();
        bool.onChange(observed::incrementAndGet);
        bool.set(false);
        bool.toggle();
        bool.set(true);
        check(changes.get() == 1 && observed.get() == 1, "Only actual changes notify observers");
        expect(NullPointerException.class, () -> bool.set(null));
        check(bool.get(), "A null value cannot replace a boolean");
        bool.reset();
        bool.reset();
        check(!bool.get() && changes.get() == 2 && observed.get() == 2, "Reset restores defaults and notifies only for an actual change");

        DoubleSetting number = new DoubleSetting("number", 2.0, 1, 5, 0.5);
        number.set(100.0);
        check(number.get() == 5, "Numbers clamp to the maximum");
        number.set(-100.0);
        check(number.get() == 1, "Numbers clamp to the minimum");
        number.set(2.26);
        check(number.get() == 2.5, "Numbers snap to the increment");
        expect(IllegalArgumentException.class, () -> number.set(Double.NaN));
        expect(IllegalArgumentException.class, () -> number.set(Double.POSITIVE_INFINITY));
        expect(IllegalArgumentException.class, () -> number.set(null));
        check(number.get() == 2.5, "Invalid numbers preserve the current value");
        number.reset();
        check(number.get() == 2, "Numeric settings reset through their validation");

        String[] modes = {"one", "two"};
        ModeSetting mode = new ModeSetting("mode", "one", modes);
        modes[1] = "modified";
        mode.cycle();
        check(mode.get().equals("two"), "Mode options are copied defensively");
        expect(IllegalArgumentException.class, () -> mode.set("unknown"));
        check(mode.get().equals("two"), "Invalid modes preserve the current value");
        mode.cycle();
        check(mode.get().equals("one"), "Mode cycling wraps after a failed update");
        mode.cycle();
        mode.reset();
        mode.cycle();
        check(mode.get().equals("two"), "Mode cycling remains synchronized after resetting");
        expect(IllegalArgumentException.class, () -> new ModeSetting("empty", "one"));

        AtomicInteger keyChanges = new AtomicInteger();
        AtomicInteger keyObserved = new AtomicInteger();
        KeybindSetting keybind = new KeybindSetting("shortcut", GLFW.GLFW_KEY_F7, null, value -> keyChanges.incrementAndGet());
        keybind.onChange(keyObserved::incrementAndGet);
        keybind.set(GLFW.GLFW_KEY_F7);
        check(keybind.get() == GLFW.GLFW_KEY_F7 && keyChanges.get() == 0 && keyObserved.get() == 0,
                "Key bindings start at their default and ignore unchanged values");
        keybind.set(GLFW.GLFW_KEY_F9);
        keybind.set(KeybindSetting.NONE);
        keybind.set(KeybindSetting.NONE);
        check(keybind.getKeyName().equals("NONE") && keyChanges.get() == 2 && keyObserved.get() == 2,
                "Key bindings can be cleared and notify both observers only on actual changes");
        keybind.reset();
        keybind.reset();
        check(keybind.get() == GLFW.GLFW_KEY_F7 && keyChanges.get() == 3 && keyObserved.get() == 3,
                "Key binding reset restores the validated default exactly once");
        expect(IllegalArgumentException.class, () -> keybind.set(null));
        for (int invalid : List.of(-100, -2, 0, 33, 40, 58, 60, 64, 94, 160, 163, 255, 270, 285, 315, 337, 349, Integer.MAX_VALUE)) {
            expect(IllegalArgumentException.class, () -> keybind.set(invalid));
            expect(IllegalArgumentException.class, () -> new KeybindSetting("invalid", invalid));
        }
        check(keybind.get() == GLFW.GLFW_KEY_F7 && keyChanges.get() == 3 && keyObserved.get() == 3,
                "Null, mouse codes and holes in the GLFW keyboard range preserve values and observers");
        for (int valid : List.of(GLFW.GLFW_KEY_SPACE, GLFW.GLFW_KEY_APOSTROPHE, GLFW.GLFW_KEY_COMMA,
                GLFW.GLFW_KEY_9, GLFW.GLFW_KEY_SEMICOLON, GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_A,
                GLFW.GLFW_KEY_RIGHT_BRACKET, GLFW.GLFW_KEY_GRAVE_ACCENT, GLFW.GLFW_KEY_WORLD_1,
                GLFW.GLFW_KEY_WORLD_2, GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_KEY_END, GLFW.GLFW_KEY_CAPS_LOCK,
                GLFW.GLFW_KEY_PAUSE, GLFW.GLFW_KEY_F1, GLFW.GLFW_KEY_F25, GLFW.GLFW_KEY_KP_0,
                GLFW.GLFW_KEY_KP_EQUAL, GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_MENU)) {
            keybind.set(valid);
            check(keybind.get() == valid, "Accept legal GLFW keyboard range endpoint: " + valid);
        }
        KeybindSetting unbound = new KeybindSetting("unbound", KeybindSetting.NONE);
        unbound.set(GLFW.GLFW_KEY_F8);
        unbound.reset();
        check(unbound.get() == KeybindSetting.NONE, "NONE is also a valid reset default");
    }

    private static void theme() throws Exception {
        ThemeManager theme = ThemeManager.get();
        expect(IllegalArgumentException.class, () -> theme.setRainbowSpeed(Float.NaN));
        expect(IllegalArgumentException.class, () -> theme.setHudBackgroundAlpha(Float.POSITIVE_INFINITY));
        expect(IllegalArgumentException.class, () -> theme.setLanguage("unsupported"));
        theme.setListMode(999);
        check(theme.getListMode() == ThemeManager.LIST_RAINBOW, "Theme list mode stays in range");
        theme.setListMode(ThemeManager.LIST_ACCENT);
        theme.setClickGuiBackdropAlpha(1.0f);
        theme.setClickGuiPanelAlpha(0.0f);
        check(theme.getClickGuiBackdropAlpha() == 0.8f && theme.getClickGuiPanelAlpha() == 0.2f,
                "ClickGUI opacity preferences stay within their supported range");
        expect(IllegalArgumentException.class, () -> theme.setClickGuiBackdropAlpha(Float.NaN));
        theme.setClickGuiBackdropAlpha(0.39f);
        theme.setClickGuiPanelAlpha(0.66f);
    }

    private static void events() throws Exception {
        List<String> calls = new ArrayList<>();
        Object high = new Object() {
            @EventHandler(priority = 10)
            private void event(ProbeEvent event) { calls.add("high"); }
        };
        Object low = new Object() {
            @EventHandler(priority = -10)
            private void event(ProbeEvent event) { calls.add("low"); }
        };
        EventBus.subscribe(low);
        EventBus.subscribe(high);
        EventBus.subscribe(high);
        EventBus.post(new ProbeEvent());
        check(calls.equals(List.of("high", "low")), "Subscriptions are unique and respect priority");
        EventBus.unsubscribe(high);
        EventBus.unsubscribe(low);
        calls.clear();
        EventBus.post(new ProbeEvent());
        check(calls.isEmpty(), "Unsubscribed listeners no longer receive events");

        AtomicInteger count = new AtomicInteger();
        Object concurrent = new Object() {
            @EventHandler
            private void event(ProbeEvent event) { count.incrementAndGet(); }
        };
        try (var executor = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 32; i++) {
                executor.submit(() -> EventBus.subscribe(concurrent));
            }
        }
        EventBus.post(new ProbeEvent());
        EventBus.unsubscribe(concurrent);
        check(count.get() == 1, "Concurrent subscriptions do not duplicate handlers");
    }

    private static void hud() {
        TestHud hud = new TestHud();
        int[][] positions = {{0, 0}, {150, 0}, {300, 0}, {0, 90}, {300, 90}, {0, 180}, {150, 180}, {300, 180}};
        HudElement.Anchor[] anchors = HudElement.Anchor.values();
        for (int i = 0; i < anchors.length; i++) {
            hud.dragTo(positions[i][0], positions[i][1], 320, 200);
            check(hud.getAnchor() == anchors[i], "HUD selects anchor " + anchors[i]);
        }
        hud.dragTo(300, 180, 320, 200);
        hud.updatePosition(640, 400);
        check(hud.getX() == 620 && hud.getY() == 380, "Bottom-right HUD follows window resizing");
        hud.setOffsetX(Integer.MAX_VALUE);
        hud.setOffsetY(Integer.MAX_VALUE);
        hud.updatePosition(320, 200);
        check(hud.getX() == 300 && hud.getY() == 180, "HUD stays entirely visible without integer overflow");
        hud.updatePosition(10, 10);
        check(hud.getX() == 0 && hud.getY() == 0, "Oversized HUD elements stay reachable");
    }

    private static void files(Path directory) throws Exception {
        Path file = directory.resolve("配置/config.json");
        JsonObject json = object("{\"中文参数\":\"挖矿预设\",\"value\":1}");
        JsonFileStore.write(file, json);
        check(JsonFileStore.read(file).equals(json), "UTF-8 configuration round-trips");
        json.addProperty("value", 2);
        JsonFileStore.write(file, json);
        check(JsonFileStore.read(file).get("value").getAsInt() == 2, "Existing files are replaced after writing");
        JsonObject invalid = new JsonObject();
        invalid.addProperty("value", Double.NaN);
        expect(IllegalArgumentException.class, () -> JsonFileStore.write(file, invalid));
        check(JsonFileStore.read(file).equals(json), "Failed serialization preserves the last complete file");
        try (var files = Files.list(file.getParent())) {
            check(files.noneMatch(path -> path.toString().endsWith(".tmp")), "Successful saves leave no temporary files");
        }
        for (String damaged : List.of("", "null", "[]", "{\"broken\":")) {
            Files.writeString(file, damaged, StandardCharsets.UTF_8);
            expect(IOException.class, () -> JsonFileStore.read(file));
        }
        expect(IllegalArgumentException.class, () -> ConfigValues.bool(object("{\"x\":\"false\"}").get("x")));
        expect(IllegalArgumentException.class, () -> ConfigValues.number(object("{\"x\":1e999}").get("x")));
        expect(IllegalArgumentException.class, () -> ConfigValues.integer(object("{\"x\":1.5}").get("x")));
        expect(IllegalArgumentException.class, () -> ConfigValues.integer(object("{\"x\":2147483648}").get("x")));
        expect(IllegalArgumentException.class, () -> ConfigValues.string(JsonNull.INSTANCE));
    }

    private static void inventorySelection() {
        SimpleContainer inventory = new SimpleContainer(46);
        List<Slot> slots = new ArrayList<>();
        for (int i = 0; i < 46; i++) slots.add(new Slot(inventory, i, 0, 0));
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.HEAD) == -1, "Empty inventory has no armor upgrade");
        for (int source : List.of(9, 35, 36, 44)) {
            inventory.setItem(source, new ItemStack(Items.DIAMOND_HELMET));
            check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.HEAD) == source,
                    "Armor selection uses menu slot IDs in both main inventory and hotbar: " + source);
            inventory.setItem(source, ItemStack.EMPTY);
        }
        inventory.setItem(5, new ItemStack(Items.IRON_HELMET));
        inventory.setItem(44, new ItemStack(Items.DIAMOND_HELMET));
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.HEAD) == 44, "Better armor replaces an occupied armor slot");
        inventory.setItem(5, new ItemStack(Items.DIAMOND_HELMET));
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.HEAD) == -1, "Equal armor does not cause repeated swaps");
        inventory.setItem(5, new ItemStack(Items.NETHERITE_HELMET));
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.HEAD) == -1, "Armor selection never downgrades an equipped piece");
        inventory.clearContent();
        for (int source : List.of(0, 1, 4, 5, 8, 45)) {
            inventory.setItem(source, new ItemStack(Items.DIAMOND_CHESTPLATE));
        }
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.CHEST) == -1,
                "Crafting, equipped armor and offhand slots are never used as storage candidates");
        inventory.clearContent();
        for (var type : List.of(EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD)) {
            var armor = switch (type) {
                case FEET -> Items.DIAMOND_BOOTS;
                case LEGS -> Items.DIAMOND_LEGGINGS;
                case CHEST -> Items.DIAMOND_CHESTPLATE;
                default -> Items.DIAMOND_HELMET;
            };
            inventory.setItem(9, new ItemStack(armor));
            check(InventoryActions.bestArmorSlot(slots, type) == 9, "Recognize armor for " + type);
            inventory.setItem(InventoryActions.armorSlot(type), new ItemStack(armor));
            check(InventoryActions.bestArmorSlot(slots, type) == -1, "Compare the correct equipped menu slot for " + type);
            inventory.clearContent();
        }
        inventory.setItem(6, new ItemStack(Items.ELYTRA));
        inventory.setItem(36, new ItemStack(Items.NETHERITE_CHESTPLATE));
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.CHEST) == -1, "Preserve an equipped elytra");
        inventory.setItem(5, new ItemStack(Items.CARVED_PUMPKIN));
        inventory.setItem(37, new ItemStack(Items.NETHERITE_HELMET));
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.HEAD) == -1, "Preserve an intentionally equipped non-armor head item");
        inventory.clearContent();
        inventory.setItem(9, new ItemStack(Items.WOLF_ARMOR));
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.FEET) == -1, "Animal body armor cannot be equipped as player boots");
        check(InventoryActions.bestArmorSlot(slots, EquipmentSlot.BODY) == -1, "Body armor is outside player armor slots");
    }

    private static void freecamMovement() {
        var forward = FreecamMovement.offset(1, 0, 0, 0, 0, false, 2);
        check(Math.abs(forward.x) < 1.0e-9 && Math.abs(forward.z - 2) < 1.0e-9,
                "Freecam forward follows yaw without moving the player");
        int left = FreecamMovement.leftImpulse(true, false);
        int right = FreecamMovement.leftImpulse(false, true);
        check(FreecamMovement.offset(0, left, 0, 0, 0, false, 1).x == 1
                        && FreecamMovement.offset(0, right, 0, 0, 0, false, 1).x == -1,
                "Facing south, freecam moves east on left and west on right");
        check(FreecamMovement.offset(0, left, 0, 90, 60, true, 1).z == 1
                        && FreecamMovement.offset(0, right, 0, 90, 60, true, 1).z == -1,
                "Facing west, freecam strafes south on left and north on right even when pitched");
        check(FreecamMovement.leftImpulse(true, true) == 0 && FreecamMovement.leftImpulse(false, false) == 0,
                "Opposing freecam strafe keys cancel and released keys stop movement");
        var diagonal = FreecamMovement.offset(1, 1, 0, 0, 0, false, 3);
        check(Math.abs(diagonal.length() - 3) < 1.0e-9, "Freecam diagonal movement is normalized to configured speed");
        var horizontal = FreecamMovement.offset(1, 0, 0, 0, 60, false, 1);
        check(Math.abs(horizontal.y) < 1.0e-9 && Math.abs(horizontal.z - 1) < 1.0e-9,
                "Horizontal freecam movement ignores camera pitch");
        var lookingDown = FreecamMovement.offset(1, 0, 0, 0, 60, true, 1);
        check(lookingDown.y < 0 && lookingDown.z > 0, "View-direction movement follows camera pitch");
        check(FreecamMovement.interpolate(2, 6, 0.25f) == 3,
                "Freecam render position interpolates between game ticks");

        boolean wasEnabled = BasaltClient.FREECAM_ENABLED;
        float oldYaw = BasaltClient.FREECAM_YAW;
        float oldPitch = BasaltClient.FREECAM_PITCH;
        try {
            BasaltClient.FREECAM_ENABLED = false;
            check(!Freecam.turnCamera(10, 10), "Mouse input stays with the player while freecam is disabled");

            BasaltClient.FREECAM_ENABLED = true;
            BasaltClient.FREECAM_YAW = 170;
            BasaltClient.FREECAM_PITCH = 80;
            check(Freecam.turnCamera(5, -20) && BasaltClient.FREECAM_YAW == 170.75f
                            && BasaltClient.FREECAM_PITCH == 77,
                    "Freecam matches vanilla mouse rotation on both axes");
            Freecam.turnCamera(0, 100);
            check(BasaltClient.FREECAM_PITCH == 90, "Freecam pitch is clamped at the upper limit");
            Freecam.turnCamera(0, -1300);
            check(BasaltClient.FREECAM_PITCH == -90, "Freecam pitch is clamped at the lower limit");
        } finally {
            BasaltClient.FREECAM_ENABLED = wasEnabled;
            BasaltClient.FREECAM_YAW = oldYaw;
            BasaltClient.FREECAM_PITCH = oldPitch;
        }
    }

    private static void fluidVision() {
        check(FluidVisionPolicy.shouldClearView(true, true, false),
                "Fluid vision clears fog in fluids");
        check(FluidVisionPolicy.shouldClearView(true, false, true),
                "Fluid vision clears view inside non-solid blocks");
        check(!FluidVisionPolicy.shouldClearView(false, true, true),
                "Fluid vision stays disabled when its module is off");
        check(!FluidVisionPolicy.shouldClearView(true, false, false),
                "Fluid vision does not alter clear-air rendering");
        for (float distance : new float[] {32, 64, 128, 256, 512}) {
            var water = FluidVisionPolicy.clearFog(distance, -8, Math.min(96, distance));
            check(water.start() >= distance && water.end() > distance,
                    "Clear water never fogs loaded terrain sooner than night vision or the render distance");
            var vines = FluidVisionPolicy.clearFog(distance, distance * 0.9f, distance);
            check(vines.start() >= distance && vines.end() > distance,
                    "Entering vines never introduces a near-camera or half-distance fog wall");
        }
        var longer = FluidVisionPolicy.clearFog(128, 512, 768);
        check(longer.start() == 512 && longer.end() == 768,
                "Fluid vision preserves already longer fog distances from other render effects");
        var noFog = FluidVisionPolicy.clearFog(128, Float.MAX_VALUE, Float.MAX_VALUE);
        check(noFog.start() == Float.MAX_VALUE && noFog.end() == Float.MAX_VALUE,
                "Fluid vision preserves disabled distance fog without overflowing");
    }

    private static void autoFishHandSelection() {
        check(AutoFishPolicy.preferredHand(true, false) == net.minecraft.world.InteractionHand.MAIN_HAND,
                "AutoFish uses a fishing rod in the main hand");
        check(AutoFishPolicy.preferredHand(false, true) == net.minecraft.world.InteractionHand.OFF_HAND,
                "AutoFish uses an offhand fishing rod when the main hand has none");
        check(AutoFishPolicy.preferredHand(true, true) == net.minecraft.world.InteractionHand.MAIN_HAND,
                "AutoFish prefers the main-hand rod when both hands have one");
        check(AutoFishPolicy.preferredHand(false, false) == null,
                "AutoFish does not select a hand when no rod is available");
    }

    private static void layout() {
        for (int width : List.of(120, 270, 320, 480, 640, 960, 1920)) {
            int height = Math.max(200, width * 9 / 16);
            ClickGuiLayout.Frame frame = ClickGuiLayout.frame(width, height);
            check(frame.searchX() >= 0
                            && frame.filterX() + frame.filterWidth() <= width
                            && frame.navX() >= 0 && frame.navX() + frame.navWidth() <= width
                            && frame.contentBottom() > frame.contentTop()
                            && frame.contentBottom() <= height,
                    "ClickGUI controls and pane viewport stay inside the screen at width " + width);

            List<Integer> paneItemCounts = Collections.nCopies(6, 17);
            List<Boolean> collapsedPanes = Collections.nCopies(6, false);
            ClickGuiLayout.Panes paneLayout = ClickGuiLayout.panes(frame, paneItemCounts,
                    collapsedPanes, 0);
            check(paneLayout.panes().size() == 6 && paneLayout.paneWidth() > 0,
                    "Horizontal category layout includes every pane at width " + width);
            boolean overlap = false;
            for (int i = 0; i < paneLayout.panes().size(); i++) {
                ClickGuiLayout.Pane a = paneLayout.panes().get(i);
                check(a.y() == frame.contentTop() && a.height() <= frame.contentBottom() - frame.contentTop(),
                        "Category panes stay inside the content viewport at width " + width);
                for (ClickGuiLayout.Pane b : paneLayout.panes().subList(i + 1, paneLayout.panes().size())) {
                    overlap |= a.x() < b.x() + b.width() && a.x() + a.width() > b.x();
                }
            }
            check(!overlap, "Horizontal category panes never overlap at width " + width);
            check((width >= 620) == (frame.navY() == frame.searchY()),
                    "Navigation and search share a row when the screen has room at width " + width);
            check(paneLayout.maxHorizontalScroll() == Math.max(0,
                            6 * (paneLayout.paneWidth() + ClickGuiLayout.PANE_GAP)
                                    - ClickGuiLayout.PANE_GAP - Math.max(1, width - 20)),
                    "Horizontal scroll exposes every category pane at width " + width);

            ClickGuiLayout.Pane firstPane = paneLayout.panes().get(0);
            List<ClickGuiLayout.Row> rows = ClickGuiLayout.rows(firstPane, 17, 0);
            check(rows.size() == 17 && rows.stream().allMatch(row -> row.width() == firstPane.width() - 6
                            && row.height() >= 20),
                    "Readable module rows retain their pane width at width " + width);
            check(ClickGuiLayout.maxVerticalScroll(firstPane.height(), 17)
                            == Math.max(0, ClickGuiLayout.PANE_HEADER_HEIGHT + 17 * ClickGuiLayout.ROW_HEIGHT
                                    - firstPane.height()),
                    "Pane scroll range exposes every module row at width " + width);
            check(ClickGuiLayout.rowAt(frame, firstPane, 17, 0,
                            firstPane.x() + 8, firstPane.y() + ClickGuiLayout.PANE_HEADER_HEIGHT + 2) == 0
                            && ClickGuiLayout.rowAt(frame, firstPane, 17, 0,
                                    firstPane.x() + 8, firstPane.y() + 2) == -1,
                    "Compact module hit targets stay within their visible rows at width " + width);
            ClickGuiLayout.Scrollbar scrollbar = ClickGuiLayout.horizontalScrollbar(frame, paneLayout,
                    paneLayout.maxHorizontalScroll());
            if (paneLayout.maxHorizontalScroll() > 0) {
                check(scrollbar.thumbX() + scrollbar.thumbWidth() <= scrollbar.x() + scrollbar.width()
                                && scrollbar.scrollAt(scrollbar.x() + scrollbar.width())
                                        == paneLayout.maxHorizontalScroll(),
                        "Horizontal scrollbar reaches the last category at width " + width);
            }
        }
        ClickGuiLayout.Panes empty = ClickGuiLayout.panes(ClickGuiLayout.frame(640, 360),
                List.of(), List.of(), 0);
        check(empty.panes().isEmpty() && empty.maxHorizontalScroll() == 0
                        && ClickGuiLayout.maxVerticalScroll(300, 0) == 0,
                "An empty category layout shows no phantom panes or scroll range");
        ClickGuiLayout.Frame compactFrame = ClickGuiLayout.frame(1280, 720);
        ClickGuiLayout.Panes compact = ClickGuiLayout.panes(compactFrame,
                List.of(11, 13, 11, 10, 11, 3), List.of(true, false, false, false, false, false), 0);
        check(compact.panes().get(0).height() == ClickGuiLayout.PANE_HEADER_HEIGHT
                        && compact.panes().get(5).height() == ClickGuiLayout.PANE_HEADER_HEIGHT
                                + 3 * ClickGuiLayout.ROW_HEIGHT,
                "Collapsed and short categories shrink to fit their content");
    }

    private static void hotbarSelection() {
        for (var item : List.of(Items.BREAD, Items.STICK, Items.COBBLESTONE, Items.BOW, Items.SHIELD)) {
            check(!HotbarSelection.isWeapon(new ItemStack(item), "全部"), "Automatic weapon selection skips a non-melee item: " + item);
        }
        check(!HotbarSelection.isWeapon(ItemStack.EMPTY, "全部"), "Automatic weapon selection skips empty slots");
        for (var item : List.of(Items.WOODEN_SWORD, Items.DIAMOND_SWORD, Items.NETHERITE_AXE, Items.TRIDENT, Items.MACE)) {
            check(HotbarSelection.isWeapon(new ItemStack(item), "全部"), "Recognize melee attack attributes: " + item);
        }
        check(!HotbarSelection.isWeapon(new ItemStack(Items.NETHERITE_AXE), "仅剑"), "Sword restriction excludes an axe");
        check(!HotbarSelection.isWeapon(new ItemStack(Items.DIAMOND_SWORD), "仅斧"), "Axe restriction excludes a sword");
        AttributeInstance damage = new AttributeInstance(Attributes.ATTACK_DAMAGE, ignored -> { });
        damage.setBaseValue(1);
        AttributeInstance speed = new AttributeInstance(Attributes.ATTACK_SPEED, ignored -> { });
        speed.setBaseValue(4);
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        ItemStack axe = new ItemStack(Items.IRON_AXE);
        check(Math.abs(HotbarSelection.withItem(damage, sword) - 7) < 1.0E-6, "Diamond sword damage includes the player base exactly once");
        check(Math.abs(HotbarSelection.withItem(speed, sword) - 1.6) < 1.0E-6, "Sword attack speed uses its main-hand modifier");
        check(Math.abs(HotbarSelection.withItem(damage, axe) - 9) < 1.0E-6, "Axe single-hit damage exceeds sword damage");
        check(HotbarSelection.withItem(damage, sword) * HotbarSelection.withItem(speed, sword)
                        > HotbarSelection.withItem(damage, axe) * HotbarSelection.withItem(speed, axe),
                "Sword sustained damage exceeds the slower axe");
        check(damage.getValue() == 1 && speed.getValue() == 4, "Scoring candidates never changes the player's attribute snapshot");
        damage.addTransientModifier(new AttributeModifier(ResourceLocation.fromNamespaceAndPath("basalt", "test_strength"), 3,
                AttributeModifier.Operation.ADD_VALUE));
        check(Math.abs(HotbarSelection.withItem(damage, sword) - 10) < 1.0E-6, "Scoring preserves non-weapon attribute bonuses");
        ItemStack custom = new ItemStack(Items.STICK);
        custom.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.builder()
                .add(Attributes.ATTACK_DAMAGE, new AttributeModifier(ResourceLocation.fromNamespaceAndPath("basalt", "custom_damage"), 20,
                        AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND).build());
        check(HotbarSelection.isWeapon(custom, "全部"), "Custom melee attributes participate in automatic selection");
        check(HotbarSelection.withItem(damage, custom) == 24, "Custom item damage uses attribute data instead of a material ranking");
        ItemStack offhand = new ItemStack(Items.STICK);
        offhand.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.builder()
                .add(Attributes.ATTACK_DAMAGE, new AttributeModifier(ResourceLocation.fromNamespaceAndPath("basalt", "offhand_damage"), 100,
                        AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.OFFHAND).build());
        check(!HotbarSelection.isWeapon(offhand, "全部"), "Offhand-only damage does not make a main-hand weapon");
        check(HotbarSelection.withItem(damage, offhand) == 4, "Scoring excludes offhand-only modifiers");
        ItemStack harvest = new ItemStack(Items.STICK);
        harvest.set(DataComponents.TOOL, new Tool(List.of(Tool.Rule.minesAndDrops(List.of(Blocks.DIAMOND_ORE), 6)), 1, 1));
        check(HotbarSelection.canHarvest(harvest, Blocks.DIAMOND_ORE.defaultBlockState()), "Tool rules determine whether ore drops can be harvested");
        check(!HotbarSelection.canHarvest(ItemStack.EMPTY, Blocks.DIAMOND_ORE.defaultBlockState()), "A fast unsuitable item must not be treated as a harvesting tool");
        check(HotbarSelection.canHarvest(ItemStack.EMPTY, Blocks.DIRT.defaultBlockState()), "Blocks without a tool requirement allow hand harvesting");
        for (var block : List.of(Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_IRON_ORE, Blocks.NETHER_GOLD_ORE,
                Blocks.NETHER_QUARTZ_ORE, Blocks.ANCIENT_DEBRIS)) {
            check(AutoMine.isOre(block.defaultBlockState()) && XRay.isOre(block), "Recognize a vanilla ore without a name substring: " + block);
        }
        for (var block : List.of(Blocks.SPORE_BLOSSOM, Blocks.DIAMOND_BLOCK, Blocks.IRON_BLOCK, Blocks.STONE)) {
            check(!AutoMine.isOre(block.defaultBlockState()) && !XRay.isOre(block), "Ore-only mining excludes decorative and storage blocks: " + block);
        }
    }

    private static void scaffold() throws Exception {
        for (int offset = 1; offset <= 4; offset++) {
            for (int layers = 1; layers <= 4; layers++) {
                List<BlockPos> targets = ScaffoldPlacement.targets(-0.1, 64, -16.01, offset, layers);
                check(targets.size() == layers && targets.stream().distinct().count() == layers,
                        "Scaffold places exactly the configured number of layers: " + offset + "/" + layers);
                check(targets.getFirst().equals(new BlockPos(-1, 64 - offset, -17))
                                && targets.getLast().equals(new BlockPos(-1, 64 - offset - layers + 1, -17)),
                        "Scaffold respects depth and floors negative coordinates: " + offset + "/" + layers);
            }
        }
        check(ScaffoldPlacement.targets(0.99, -60, 15.99, 1, 1).equals(List.of(new BlockPos(0, -61, 15))),
                "One configured layer never plans extra blocks above or below the target");
        expect(IllegalArgumentException.class, () -> ScaffoldPlacement.targets(0, 64, 0, 0, 1));
        expect(IllegalArgumentException.class, () -> ScaffoldPlacement.targets(0, 64, 0, 1, 5));

        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        List<ItemStack> hotbar = List.of(new ItemStack(Items.DIAMOND_PICKAXE), ItemStack.EMPTY,
                new ItemStack(Items.TORCH), new ItemStack(Items.SAND), new ItemStack(Items.COBBLESTONE),
                new ItemStack(Items.OAK_PLANKS), ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY);
        check(ScaffoldPlacement.blockSlots(hotbar, 0, true).equals(List.of(4, 5)),
                "A tool in the first hotbar slot does not stop automatic block selection");
        check(ScaffoldPlacement.blockSlots(hotbar, 5, true).equals(List.of(5, 4)), "Prefer the selected usable stack before switching slots");
        check(ScaffoldPlacement.blockSlots(hotbar, 0, false).isEmpty(), "Disabling automatic selection preserves a selected tool");
        check(ScaffoldPlacement.blockSlots(hotbar, 5, false).equals(List.of(5)), "Manual selection can still place from the selected block stack");
        check(ScaffoldPlacement.blockSlots(List.of(), -1, true).isEmpty(), "An empty hotbar has no block candidates");
        for (var item : List.of(Items.STONE, Items.OAK_PLANKS, Items.GLASS, Items.WHITE_WOOL)) {
            check(ScaffoldPlacement.isBuildingBlock(new ItemStack(item)), "Accept a solid building block: " + item);
        }
        for (var item : List.of(Items.TORCH, Items.SAND, Items.GRAVEL, Items.TNT, Items.MAGMA_BLOCK,
                Items.CHEST, Items.OAK_SLAB, Items.WATER_BUCKET, Items.POWDER_SNOW_BUCKET,
                Items.CRAFTING_TABLE, Items.NOTE_BLOCK, Items.RESPAWN_ANCHOR)) {
            check(!ScaffoldPlacement.isBuildingBlock(new ItemStack(item)), "Skip an unsuitable building item: " + item);
        }
        check(!ScaffoldPlacement.isBuildingBlock(ItemStack.EMPTY), "An empty stack cannot be placed");

        BlockPos target = new BlockPos(-1, 63, -17);
        Scaffold scaffold = new Scaffold();
        BooleanSetting held = (BooleanSetting)scaffold.getSettings().stream().filter(s -> s.getName().startsWith("仅用主手")).findFirst().orElseThrow();
        BooleanSetting replace = (BooleanSetting)scaffold.getSettings().stream().filter(s -> s.getName().startsWith("创造模式")).findFirst().orElseThrow();
        check(!held.get() && !replace.get(), "Existing scaffolding configs remain non-destructive");
        held.set(true);
        for (var s : scaffold.getSettings()) if (List.of("自动选方块", "允许副手方块", "放置后切回").contains(s.getName()))
            check(!s.isVisible(), "Main hand mode owns material selection");
        var stone = new TestBlocks(Map.of(target, Blocks.STONE.defaultBlockState()));
        check(ScaffoldPlacement.canReplaceFloor(stone, target, hotbar.get(5)), "Creative replacement on dry stone");
        for (var item : List.of(Items.STONE, Items.DIAMOND_PICKAXE, Items.SAND, Items.CHEST))
            check(!ScaffoldPlacement.canReplaceFloor(stone, target, new ItemStack(item)), "Same or invalid replacement: " + item);
        for (var block : List.of(Blocks.BEDROCK, Blocks.CHEST, Blocks.WATER, Blocks.CRAFTING_TABLE, Blocks.AIR, Blocks.TORCH))
            check(!ScaffoldPlacement.canReplaceFloor(new TestBlocks(Map.of(target, block.defaultBlockState())), target, hotbar.get(5)), "Protected floor: " + block);
        check(TreeHarvest.isTrunk(Blocks.OAK_LOG.defaultBlockState()), "Recognize oak trunk");
        for (Direction.Axis axis : Direction.Axis.values()) {
            var log = Blocks.OAK_LOG.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS, axis);
            check(TreeHarvest.upright(log) == (axis == Direction.Axis.Y), "Only upright logs are tree targets: " + axis);
        }
        for (var soil : List.of(Blocks.FARMLAND, Blocks.SOUL_SAND)) {
            var shape = soil.defaultBlockState().getShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            double y = mc.basalt.client.system.modules.world.AutoReplantPolicy.soilAim(shape);
            BlockHitResult hit = shape.clip(new Vec3(0.5, 2.6, 0.5), new Vec3(0.5, y, 0.5), BlockPos.ZERO);
            check(hit != null && hit.getDirection() == Direction.UP, "Replant ray reaches the real soil surface: " + soil);
        }
        for (var block : List.of(Blocks.STRIPPED_OAK_LOG, Blocks.OAK_WOOD, Blocks.OAK_PLANKS, Blocks.CHEST, Blocks.STONE))
            check(!TreeHarvest.isTrunk(block.defaultBlockState()), "Avoid construction material: " + block);
        check(TreeHarvest.naturalLeaves(Blocks.OAK_LEAVES.defaultBlockState()), "Natural canopy accepted");
        check(!TreeHarvest.naturalLeaves(Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.PERSISTENT, true)), "Player-placed leaves rejected");
        Vec3 eye = Vec3.atCenterOf(target).add(0, 2.12, 0);
        for (Direction direction : Direction.values()) {
            BlockPos support = target.relative(direction);
            List<BlockHitResult> hits = ScaffoldPlacement.supportFaces(new TestBlocks(Map.of(support, Blocks.STONE.defaultBlockState())), target, eye, 6);
            check(hits.size() == 1 && hits.getFirst().getBlockPos().equals(support)
                            && hits.getFirst().getDirection() == direction.getOpposite()
                            && hits.getFirst().getBlockPos().relative(hits.getFirst().getDirection()).equals(target),
                    "Click the supporting neighbor toward the target: " + direction);
            Vec3 expected = Vec3.atCenterOf(target).add(Vec3.atLowerCornerOf(direction.getNormal()).scale(0.5));
            check(hits.getFirst().getLocation().distanceToSqr(expected) < 1.0e-10, "Hit the shared face center: " + direction);
        }
        check(ScaffoldPlacement.supportFaces(new TestBlocks(Map.of()), target, eye, 6).isEmpty(), "Do not click empty space without supporting blocks");
        TestBlocks floor = new TestBlocks(Map.of(target.below(), Blocks.STONE.defaultBlockState()));
        check(ScaffoldPlacement.supportFaces(floor, target, eye, 2).isEmpty(), "Supporting faces outside interaction reach are rejected");
        for (var block : List.of(Blocks.CHEST, Blocks.CRAFTING_TABLE, Blocks.NOTE_BLOCK, Blocks.ANVIL, Blocks.SHORT_GRASS)) {
            check(ScaffoldPlacement.supportFaces(new TestBlocks(Map.of(target.below(), block.defaultBlockState())), target, eye, 6).isEmpty(),
                    "Skip replaceable or interactive support: " + block);
        }
        List<BlockHitResult> sorted = ScaffoldPlacement.supportFaces(new TestBlocks(Map.of(target.below(), Blocks.STONE.defaultBlockState(),
                target.above(), Blocks.STONE.defaultBlockState())), target, eye, 6);
        check(sorted.getFirst().getBlockPos().equals(target.above()), "Try the nearest valid supporting face first");
    }

    private record TestBlocks(Map<BlockPos, BlockState> blocks) implements BlockGetter {
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return 384; }
        @Override public int getMinBuildHeight() { return -64; }
    }

    private static void modulesAndPresets(Path directory) throws Exception {
        Platform previousPlatform = BasaltClient.PLATFORM;
        List<Module> registry = Modules.get().getAll();
        List<Module> previousModules = new ArrayList<>(registry);
        HudManager hud = HudManager.get();
        InfoElement info = (InfoElement) hud.getByName("Info");
        boolean addedInfo = info == null;
        if (addedInfo) {
            info = new InfoElement();
            hud.getElements().add(info);
        }
        InfoElement infoElement = info;
        TestModule first = new TestModule("First");
        TestModule second = new TestModule("Second");
        registry.clear();
        registry.add(first);
        registry.add(second);
        BasaltClient.PLATFORM = new TestPlatform(directory);
        try {
            Modules.get().onKey(new KeyEvent(GLFW.GLFW_KEY_UNKNOWN, 0, GLFW.GLFW_PRESS, 0));
            check(!first.isEnabled() && !second.isEnabled(), "Fn/unknown keys cannot toggle unbound modules");
            Modules.get().onKey(new KeyEvent(-104, 0, GLFW.GLFW_PRESS, 0));
            Modules.get().onMouse(new MouseEvent(-1, GLFW.GLFW_PRESS, 0));
            check(!first.isEnabled() && !second.isEnabled(), "Invalid input does not reach key or mouse bindings");
            ModuleConfig.applyPreset(object("{\"First\":{\"enabled\":true,\"key\":-104,\"settings\":{\"number\":4,\"mode\":\"two\"}}}"));
            check(first.isEnabled() && !second.isEnabled(), "Presets enable included modules and disable missing ones");
            check(first.numberAtEnable == 4 && first.getKey() == -104, "Settings and mouse bindings load before onEnable");
            JsonObject snapshot = ModuleConfig.capture();
            expect(IllegalArgumentException.class, () -> ModuleConfig.applyPreset(object(
                    "{\"First\":{\"enabled\":false},\"Second\":{\"enabled\":\"broken\"}}")));
            check(ModuleConfig.capture().equals(snapshot), "Invalid presets leave every module unchanged");
            accountModuleRebinding(first, second);
            ModuleConfig.loadConfig(object("{\"First\":{\"enabled\":false},\"Second\":{\"settings\":{\"number\":7}}}"), List.of(second));
            check(first.isEnabled() && second.number.get() == 7, "Late addon restoration changes only selected modules");
            ModuleConfig.loadConfig(object("{\"DisableDeadMobTargeting\":{\"enabled\":true}}"));
            check(!ModuleConfig.capture().has("DisableDeadMobTargeting"), "Removed dead-targeting option is ignored in old configuration");

            ModuleConfig.loadConfig(object("{\"First\":{\"enabled\":true,\"settings\":{\"number\":\"NaN\",\"mode\":\"one\"}},\"Second\":false}"));
            check(first.number.get() == 4 && first.mode.get().equals("one"), "Configuration skips invalid fields and keeps valid settings");
            ModuleConfig.applyPreset(object("{\"First\":{\"enabled\":true}}"));
            check(first.getKey() == -104, "Old presets without key bindings keep existing bindings");
            Module.batchApplying = true;
            ModuleConfig.applyPreset(snapshot);
            check(Module.batchApplying, "Nested batch application restores the previous flag");
            Module.batchApplying = false;

            for (String invalid : List.of("../escape", "", "a/b", "NUL", "con", "COM1", "a".repeat(33))) {
                check(!PresetManager.isValidName(invalid) && !PresetManager.save(invalid)
                        && !PresetManager.apply(invalid) && !PresetManager.delete(invalid), "Reject invalid preset name: " + invalid);
            }
            check(PresetManager.save("挖矿"), "Save a Chinese preset name");
            check("挖矿".equals(PresetManager.getActivePreset()), "Successful saves mark the active preset");
            first.number.set(3.0);
            check(PresetManager.getActivePreset() == null, "Setting edits invalidate the active preset");
            check(PresetManager.apply("挖矿") && first.number.get() == 4, "Presets restore saved settings");
            first.setKey(65);
            check(PresetManager.getActivePreset() == null, "Key binding edits invalidate the active preset");
            check(PresetManager.apply("挖矿") && first.getKey() == -104, "Presets restore saved key bindings");

            Path presets = directory.resolve("basalt/presets");
            Files.createDirectory(presets.resolve("directory.json"));
            Files.writeString(presets.resolve(".json"), "{}");
            check(PresetManager.list().equals(List.of("挖矿")), "Lists exclude directories and invalid names");
            check(!PresetManager.save("directory"), "A file-system save failure is reported");
            check("挖矿".equals(PresetManager.getActivePreset()), "Failed saves preserve the previous active preset");
            Files.writeString(presets.resolve("bad.json"), "{\"modules\":[]}");
            check(!PresetManager.apply("bad") && "挖矿".equals(PresetManager.getActivePreset()), "Failed loads preserve the active preset");
            JsonObject beforeFailure = ModuleConfig.capture();
            Files.writeString(presets.resolve("failure.json"), "{\"modules\":{\"Second\":{\"enabled\":true}}}");
            second.failOnEnable = true;
            check(!PresetManager.apply("failure"), "Module activation failures are reported");
            check(!second.isEnabled() && second.cleanedUp, "A failed activation disables and cleans up the module");
            check(ModuleConfig.capture().equals(beforeFailure) && "挖矿".equals(PresetManager.getActivePreset()),
                    "Activation failures restore module state and the active preset marker");
            second.failOnEnable = false;
            check(PresetManager.delete("挖矿") && PresetManager.getActivePreset() == null, "Deleting the active preset clears its marker");
            check(!PresetManager.delete("挖矿"), "Deleting a missing preset reports failure");

            Path config = directory.resolve("basalt/config.json");
            JsonObject absent = object("{\"key\":66,\"settings\":{\"number\":6,\"extra\":\"冶炼\"}}");
            JsonObject optional = object("{\"modules\":{\"BadAddon\":false,\"DisableDeadMobTargeting\":{}}}");
            optional.getAsJsonObject("modules").add("OptionalAddon", absent);
            JsonFileStore.write(config, optional);
            ConfigManager.load(config);
            JsonObject preservedModules = ConfigManager.captureModules();
            check(absent.equals(preservedModules.get("OptionalAddon")) && !preservedModules.has("BadAddon")
                            && !preservedModules.has("DisableDeadMobTargeting"),
                    "An absent addon keeps its complete configuration across saves without reviving deleted modules");
            check(!ModuleConfig.capture().has("OptionalAddon"), "Absent addons do not leak into presets");
            TestModule addon = new TestModule("OptionalAddon");
            registry.add(addon);
            try {
                ModuleConfig.loadConfig(preservedModules, List.of(addon));
                check(addon.number.get() == 6 && addon.getKey() == 66, "Late registration can restore preserved settings");
                addon.number.set(7.0);
                check(ConfigManager.captureModules().getAsJsonObject("OptionalAddon").getAsJsonObject("settings")
                                .get("number").getAsInt() == 7, "Live addon values supersede the preserved snapshot");
            } finally {
                registry.remove(addon);
            }
            ConfigManager.load(directory.resolve("new-profile.json"));
            check(!ConfigManager.captureModules().has("OptionalAddon"), "New configurations cannot inherit an absent addon");
            JsonFileStore.write(config, object("{\"modules\":{\"First\":{\"enabled\":false,\"settings\":{\"number\":2}}},"
                    + "\"theme\":{\"rainbowSpeed\":\"invalid\",\"rainbow\":true,\"language\":\"en\","
                    + "\"onlyEnabledModules\":true,\"moduleTooltips\":false,\"categoryCounts\":false,"
                    + "\"clickGuiBackdropAlpha\":0.5,\"clickGuiPanelAlpha\":0.8},"
                    + "\"hud\":{\"visible\":false,\"notifications\":false,"
                    + "\"Info\":{\"enabled\":true,\"coordinates\":false,\"fps\":true}}}"));
            ConfigManager.load(config);
            check(!first.isEnabled() && first.number.get() == 2, "Configuration restores module state and parameters");
            check(ThemeManager.get().isRainbow() && ThemeManager.get().getLanguage().equals("en"),
                    "An invalid theme field does not prevent other fields from loading");
            check(ThemeManager.get().isOnlyEnabledModules() && !ThemeManager.get().isModuleTooltipsEnabled()
                            && !ThemeManager.get().isCategoryCountsEnabled()
                            && ThemeManager.get().getClickGuiBackdropAlpha() == 0.5f
                            && ThemeManager.get().getClickGuiPanelAlpha() == 0.8f
                            && !HudManager.get().isVisible() && !HudManager.get().isNotificationsVisible()
                            && !infoElement.isCoordinatesVisible() && infoElement.isFpsVisible(),
                    "Configuration restores the expanded interface and HUD preferences");
            check(!Module.batchApplying, "Configuration loading restores the batch flag");
            String damaged = "{\"modules\":";
            Files.writeString(config, damaged, StandardCharsets.UTF_8);
            ConfigManager.load(config);
            try (var backups = Files.list(config.getParent())) {
                List<Path> preserved = backups.filter(path -> path.getFileName().toString().startsWith("config.json.broken-")).toList();
                check(preserved.size() == 1 && Files.readString(preserved.getFirst()).equals(damaged),
                        "Damaged configuration is preserved before future saves");
            }
        } finally {
            Module.batchApplying = true;
            first.setEnabled(false);
            second.setEnabled(false);
            Module.batchApplying = false;
            registry.clear();
            registry.addAll(previousModules);
            BasaltClient.PLATFORM = previousPlatform;
            PresetManager.invalidateActive();
            ThemeManager.get().setRainbow(false);
            ThemeManager.get().setLanguage("zh");
            ThemeManager.get().setOnlyEnabledModules(false);
            ThemeManager.get().setModuleTooltipsEnabled(true);
            ThemeManager.get().setCategoryCountsEnabled(true);
            ThemeManager.get().setClickGuiBackdropAlpha(0.39f);
            ThemeManager.get().setClickGuiPanelAlpha(0.66f);
            HudManager.get().setVisible(true);
            HudManager.get().setNotificationsVisible(true);
            infoElement.setCoordinatesVisible(true);
            infoElement.setFpsVisible(true);
            if (addedInfo) {
                HudManager.get().getElements().remove(infoElement);
            }
        }
    }

    private static JsonObject object(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static void accountModuleRebinding(TestModule first, TestModule second) throws Exception {
        var initialized = Modules.class.getDeclaredField("initialized"); initialized.setAccessible(true);
        boolean previousInitialized = initialized.getBoolean(Modules.get());
        boolean previousBatch = Module.batchApplying;
        initialized.setBoolean(Modules.get(), true); Module.batchApplying = true;
        int enabled = first.enableCalls, disabled = first.disableCalls;
        JsonObject before = ModuleConfig.capture();
        try {
            mc.basalt.client.session.SessionIsolation.rebindForegroundModules(() -> {
                check(!first.isEnabled() && !second.isEnabled(), "Old-account module runtime is released before binding the new account");
                check(Module.batchApplying, "Account switch cannot persist transient disabled states");
            });
            check(first.isEnabled() && !second.isEnabled(), "Account switch restores enabled choices without enabling previously disabled modules");
            check(first.enableCalls == enabled + 1 && first.disableCalls == disabled + 1,
                    "Account switch runs real cleanup and initialization instead of retaining old player references");
            check(ModuleConfig.capture().equals(before), "Account switch retains key bindings, settings and module enabled state");
            check(Module.batchApplying, "Account rebinding preserves an outer configuration batch");
            Module.batchApplying = false;
            expect(IllegalStateException.class, () -> mc.basalt.client.session.SessionIsolation.rebindForegroundModules(() -> {
                throw new IllegalStateException("Expected binding failure");
            }));
            check(!first.isEnabled() && !second.isEnabled() && !Module.batchApplying,
                    "Failed binding leaves gameplay modules safely disabled and always unwinds the batch flag");
            Module.batchApplying = true; first.enable(); second.enable();
            first.failOnEnable = true;
            mc.basalt.client.session.SessionIsolation.rebindForegroundModules(() -> { });
            check(!first.isEnabled() && second.isEnabled() && Module.batchApplying,
                    "One failed module initialization cannot prevent the remaining modules from rebinding");
            first.failOnEnable = false; first.enable();
            first.failOnDisable = true;
            mc.basalt.client.session.SessionIsolation.rebindForegroundModules(() -> { });
            check(!first.isEnabled() && second.isEnabled(),
                    "Failed old-player cleanup stays disabled without leaving unrelated modules on the old binding");
            first.failOnDisable = false; first.enable(); second.disable();
            check(ModuleConfig.capture().equals(before), "Rebinding failure recovery preserves original settings and key bindings");
            Module.batchApplying = false;
            mc.basalt.client.session.SessionIsolation.rebindForegroundModules(() -> { });
            check(first.isEnabled() && !second.isEnabled() && !Module.batchApplying,
                    "Normal account rebinding does not leave configuration saving suspended");
        } finally { initialized.setBoolean(Modules.get(), previousInitialized); Module.batchApplying = previousBatch; }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        checks++;
    }

    private static void expect(Class<? extends Throwable> type, ThrowingRunnable action) throws Exception {
        try {
            action.run();
        } catch (Throwable failure) {
            if (!type.isInstance(failure)) {
                throw new AssertionError("Expected " + type.getSimpleName() + " but got " + failure, failure);
            }
            checks++;
            return;
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static final class ProbeEvent extends Event {
    }

    private static final class TestModule extends Module {
        final DoubleSetting number = new DoubleSetting("number", 1.0, 0, 10, 1);
        final ModeSetting mode = new ModeSetting("mode", "one", "one", "two");
        double numberAtEnable;
        boolean failOnEnable, failOnDisable;
        boolean cleanedUp;
        int enableCalls, disableCalls;

        TestModule(String name) {
            super(name, name, "Regression probe", Category.Misc);
            addSetting(number);
            addSetting(mode);
        }

        @Override
        public void onEnable() {
            enableCalls++;
            numberAtEnable = number.get();
            if (failOnEnable) {
                throw new IllegalStateException("Expected activation failure");
            }
        }

        @Override
        public void onDisable() {
            disableCalls++;
            cleanedUp = true;
            if (failOnDisable) throw new IllegalStateException("Expected cleanup failure");
        }
    }

    private static final class TestHud extends HudElement {
        TestHud() { super("probe", Anchor.TOP_LEFT, 0, 0); }
        @Override public void render(GuiGraphics context, float tickDelta) { }
        @Override public int getWidth() { return 20; }
        @Override public int getHeight() { return 20; }
    }

    private record TestPlatform(Path directory) implements Platform {
        @Override public String getLoaderName() { return "test"; }
        @Override public String getModVersion() { return "test"; }
        @Override public Path getGameDir() { return directory; }
        @Override public void registerKeyMapping(KeyMapping mapping) { }
    }
}
