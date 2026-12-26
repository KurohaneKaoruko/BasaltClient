package mc.basalt.client.system.config;

import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.movement.AutoRocket;
import mc.basalt.client.system.modules.player.PearlThrow;
import mc.basalt.client.system.modules.world.AirPlace;
import mc.basalt.client.system.settings.Setting;
import mc.basalt.client.utils.RocketItems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.FireworkExplosion;
import net.minecraft.world.item.component.Fireworks;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** Component safety and old/new configuration compatibility; actual interactions use the dev server fixture. */
public final class UtilityInteractionTests {
    private static int checks;

    public static void main(String[] args) {
        check(!RocketItems.isNonExplosiveRocket(ItemStack.EMPTY), "Empty stacks cannot boost");
        check(!RocketItems.isNonExplosiveRocket(new ItemStack(Items.FIREWORK_STAR)), "A star cannot boost");
        check(!RocketItems.isNonExplosiveRocket(new ItemStack(Items.ENDER_PEARL)), "Other instant-use items cannot boost");
        ItemStack rocket = new ItemStack(Items.FIREWORK_ROCKET);
        check(RocketItems.isNonExplosiveRocket(rocket), "Default rockets are eligible");
        rocket.set(DataComponents.FIREWORKS, new Fireworks(3, List.of()));
        check(RocketItems.isNonExplosiveRocket(rocket), "Long flight duration alone does not imply an explosion");
        rocket.set(DataComponents.FIREWORKS, new Fireworks(1, List.of(FireworkExplosion.DEFAULT)));
        check(!RocketItems.isNonExplosiveRocket(rocket), "An explosion component excludes the rocket");
        rocket.setCount(0);
        check(!RocketItems.isNonExplosiveRocket(rocket), "An exhausted rocket stack cannot boost");

        var registry = Modules.get().getAll();
        var previous = new ArrayList<>(registry);
        boolean previousBatch = Module.batchApplying;
        Module.batchApplying = true;
        try {
            var pearl = new PearlThrow();
            var autoRocket = new AutoRocket();
            var air = new AirPlace();
            registry.clear();
            registry.addAll(List.of(pearl, autoRocket, air));
            var defaults = ModuleConfig.capture();
            var saved = defaults.deepCopy();
            saved.getAsJsonObject("PearlThrow").getAsJsonObject("settings").addProperty("投掷按键", GLFW.GLFW_KEY_B);
            saved.getAsJsonObject("AutoRocket").getAsJsonObject("settings").addProperty("补推间隔tick", 55);
            saved.getAsJsonObject("AirPlace").getAsJsonObject("settings").addProperty("放置距离", 3.1);
            ModuleConfig.loadConfig(saved);
            check(value(pearl, "投掷按键").equals(GLFW.GLFW_KEY_B), "Custom pearl shortcut restores");
            check(value(autoRocket, "补推间隔tick").equals(55.0), "Rocket interval restores");
            check(Math.abs((Double) value(air, "放置距离") - 3.1) < 0.001, "Air placement distance restores");
            check(ModuleConfig.capture().equals(saved), "New utility configuration round-trips without schema changes");
            ModuleConfig.applyPreset(defaults);
            check(value(pearl, "投掷按键").equals(GLFW.GLFW_KEY_V), "Preset restores the default pearl shortcut");
            ModuleConfig.loadConfig(new com.google.gson.JsonObject());
            check(ModuleConfig.capture().equals(defaults), "Old configurations without utility entries preserve defaults");
            check(!pearl.isEnabled() && !autoRocket.isEnabled() && !air.isEnabled(), "Old configuration cannot enable new utility modules");
        } finally {
            registry.clear();
            registry.addAll(previous);
            Module.batchApplying = previousBatch;
        }
        System.out.println("Utility interaction checks passed: " + checks);
    }

    private static Object value(Module module, String name) {
        return module.getSettings().stream().filter(setting -> setting.getName().equals(name)).findFirst().map(Setting::get).orElseThrow();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
