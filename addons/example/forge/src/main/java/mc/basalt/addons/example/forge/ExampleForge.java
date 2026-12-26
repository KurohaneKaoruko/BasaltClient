package mc.basalt.addons.example.forge;

import mc.basalt.addons.example.ExampleAddon;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;

@Mod("basaltexample")
public final class ExampleForge {
    public ExampleForge() {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            FMLJavaModLoadingContext.get().getModEventBus().addListener(this::setup);
        }
    }

    private void setup(FMLClientSetupEvent event) {
        event.enqueueWork(ExampleAddon::init);
    }
}
