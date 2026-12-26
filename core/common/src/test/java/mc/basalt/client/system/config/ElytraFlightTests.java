package mc.basalt.client.system.config;

import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.movement.ElytraFlightPolicy;
import mc.basalt.client.system.modules.movement.ElytraFly;
import mc.basalt.client.system.settings.Setting;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;

/** Physics invariants, wing durability boundaries, and both modes' saved settings. */
public final class ElytraFlightTests {
    private static int checks;

    public static void main(String[] args) {
        check(ElytraFlightPolicy.screenAllowed(true, false, false), "Normal gameplay can pilot a glide");
        check(ElytraFlightPolicy.screenAllowed(false, true, false), "Inventory and accessory inventory screens preserve flight");
        check(!ElytraFlightPolicy.screenAllowed(false, false, false), "Other screens do not acquire flight controls");
        check(!ElytraFlightPolicy.screenAllowed(false, true, true), "A genuinely paused world never advances flight");
        vector(ElytraFlightPolicy.level(1, 0, 0, 0, 1, 0.5), new Vec3(0, 0, 1), "South forward");
        vector(ElytraFlightPolicy.level(1, 0, 0, 90, 1, 0.5), new Vec3(-1, 0, 0), "West forward");
        vector(ElytraFlightPolicy.level(0, 1, 0, 0, 1, 0.5), new Vec3(-1, 0, 0), "Right faces west when looking south");
        vector(ElytraFlightPolicy.level(0, -1, 0, 90, 1, 0.5), new Vec3(0, 0, 1), "Left faces south when looking west");
        vector(ElytraFlightPolicy.level(-1, 0, -1, 0, 1, 0.5), new Vec3(0, -0.5, -1), "Backward descent");
        vector(ElytraFlightPolicy.level(0, 0, 0, 123, 2, 1), Vec3.ZERO, "Released input hovers");
        Vec3 diagonal = ElytraFlightPolicy.level(1, 1, 1, 45, 1.6, 0.5);
        vector(diagonal, new Vec3(-1.6, 0.5, 0), "Forward and right while facing southwest travel west");
        check(Math.abs(diagonal.horizontalDistance() - 1.6) < 1e-9, "Diagonal input cannot exceed horizontal speed");
        check(diagonal.y == 0.5, "Vertical control keeps its independent speed");
        vector(ElytraFlightPolicy.glide(Vec3.ZERO, 0, -30, 1, 2, false),
                new Vec3(0, 0.5, Math.sqrt(0.75)), "Looking up produces a climb");
        vector(ElytraFlightPolicy.glide(Vec3.ZERO, 0, 90, 1, 2, false), new Vec3(0, -1, 0), "Looking down dives");
        vector(ElytraFlightPolicy.glide(Vec3.ZERO, 36000, 0, 1, 2, false), new Vec3(0, 0, 1), "Full yaw turns preserve heading");
        Vec3 current = Vec3.ZERO;
        for (int tick = 0; tick < 12; tick++) {
            Vec3 next = ElytraFlightPolicy.glide(current, 0, 0, 1, 0.12, false);
            check(next.subtract(current).length() <= 0.120000001, "Glide acceleration remains bounded");
            current = next;
        }
        vector(current, new Vec3(0, 0, 1), "Glide reaches configured speed without rockets");
        Vec3 turn = ElytraFlightPolicy.glide(current, 90, -30, 1, 0.12, false);
        check(turn.x < 0 && turn.y > 0 && turn.z > 0, "Turns retain momentum while steering toward the new view");
        check(turn.subtract(current).length() <= 0.120000001, "A turn uses the same acceleration bound");
        for (int tick = 0; tick < 12; tick++) current = ElytraFlightPolicy.glide(current, 0, 0, 1, 0.12, true);
        vector(current, Vec3.ZERO, "Holding brake reaches a complete stop without reversing");

        check(!ElytraFlightPolicy.usableWings(ItemStack.EMPTY), "Empty chest cannot fly");
        check(!ElytraFlightPolicy.usableWings(new ItemStack(Items.DIAMOND_CHESTPLATE)), "Armor cannot fly");
        ItemStack wings = new ItemStack(Items.ELYTRA);
        check(ElytraFlightPolicy.usableWings(wings), "Fresh elytra can fly");
        wings.setDamageValue(wings.getMaxDamage() - 2);
        check(ElytraFlightPolicy.usableWings(wings), "Two durability points remain usable");
        wings.setDamageValue(wings.getMaxDamage() - 1);
        check(!ElytraFlightPolicy.usableWings(wings), "One remaining durability point cannot fly");
        settings();
        System.out.println("Elytra flight checks passed: " + checks);
    }

    private static void settings() {
        var registry = Modules.get().getAll();
        var previous = new ArrayList<>(registry);
        boolean previousBatch = Module.batchApplying;
        Module.batchApplying = true;
        try {
            var flight = new ElytraFly();
            registry.clear();
            registry.add(flight);
            var defaults = ModuleConfig.capture();
            check(setting(flight, "垂直速度(格/tick)").isVisible() && !setting(flight, "推进加速度").isVisible(),
                    "Level mode exposes vertical controls");
            var saved = defaults.deepCopy();
            var options = saved.getAsJsonObject("ElytraFly").getAsJsonObject("settings");
            options.addProperty("模式", "无烟花滑翔");
            options.addProperty("飞行速度(格/tick)", 1.6);
            options.addProperty("推进加速度", 0.2);
            options.addProperty("离地后自动展开", false);
            ModuleConfig.loadConfig(saved);
            check(ModuleConfig.capture().equals(saved), "Glide mode and flight settings round-trip in the existing config format");
            check(!setting(flight, "垂直速度(格/tick)").isVisible() && setting(flight, "推进加速度").isVisible(),
                    "Glide mode exposes acceleration controls");
            ModuleConfig.applyPreset(defaults);
            check(ModuleConfig.capture().equals(defaults), "Presets restore level mode and all defaults");
            ModuleConfig.loadConfig(new com.google.gson.JsonObject());
            check(!flight.isEnabled() && ModuleConfig.capture().equals(defaults), "Old configs leave the new flight module disabled");
        } finally {
            registry.clear();
            registry.addAll(previous);
            Module.batchApplying = previousBatch;
        }
    }

    private static Setting<?> setting(Module module, String name) {
        return module.getSettings().stream().filter(option -> option.getName().equals(name)).findFirst().orElseThrow();
    }

    private static void vector(Vec3 actual, Vec3 expected, String message) {
        check(actual.distanceTo(expected) < 1e-9, message);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
