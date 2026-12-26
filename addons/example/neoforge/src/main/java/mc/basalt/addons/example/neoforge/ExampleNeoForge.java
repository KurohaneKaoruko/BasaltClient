package mc.basalt.addons.example.neoforge;

import mc.basalt.addons.example.ExampleAddon;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@Mod(value = "basaltexample", dist = Dist.CLIENT)
public final class ExampleNeoForge {
    public ExampleNeoForge(IEventBus modEventBus) {
        modEventBus.addListener(this::setup);
    }

    private void setup(FMLClientSetupEvent event) {
        event.enqueueWork(ExampleAddon::init);
    }
}
