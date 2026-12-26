package mc.basalt.client.system.modules.tweaks;

import mc.basalt.client.event.EventBus;
import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.session.SessionIsolation;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.modules.Modules;
import mc.basalt.client.system.modules.ai.AIControl;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

import java.util.function.Consumer;

/** Shared lifecycle for tweaks, including cleanup while every tweak is disabled. */
public final class TweakRuntime {
    private static final TweakRuntime INSTANCE = new TweakRuntime();
    private Entity player;
    private Level level;

    private TweakRuntime() { }

    public static void register(Consumer<Module> add) {
        java.util.List<Module> features = new java.util.ArrayList<>();
        TweakInventory.register(features::add);
        TweakInput.register(features::add);
        TweakPlacement.register(features::add);
        TweakDisplay.register(features::add);
        TweakWorld.register(features::add);
        TweakGroups.register(features, add);
        EventBus.subscribe(INSTANCE);
    }

    public static boolean active() {
        Minecraft client = Minecraft.getInstance();
        return Modules.initialized() && client != null && client.player != null && client.level != null
                && client.gameMode != null && client.player.isAlive() && !client.player.isSpectator()
                && client.screen == null && !SessionIsolation.isBackgroundContext()
                && !AIControl.isMouseDetached() && !mc.basalt.client.system.modules.ai.AILocalControl.active()
                && !TweakModule.enabled("Blink") && !TweakModule.enabled("Freecam");
    }

    @EventHandler(priority = 200)
    public void tick(TickEvent.Pre event) {
        Minecraft client = Minecraft.getInstance();
        if (SessionIsolation.isBackgroundContext()) return;
        if (player != client.player || level != client.level) {
            TweakInput.reset();
            TweakInventory.reset();
            TweakPlacement.reset();
            TweakDisplay.reset();
            player = client.player;
            level = client.level;
        }
        TweakInput.tick();
        TweakInventory.tick();
        TweakPlacement.tick();
        TweakDisplay.tick();
        TweakWorld.tick();
    }
}
