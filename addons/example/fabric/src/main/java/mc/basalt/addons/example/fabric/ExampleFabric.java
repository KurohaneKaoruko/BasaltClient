package mc.basalt.addons.example.fabric;

import mc.basalt.addons.example.ExampleAddon;
import net.fabricmc.api.ClientModInitializer;

public final class ExampleFabric implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ExampleAddon.init();
    }
}
