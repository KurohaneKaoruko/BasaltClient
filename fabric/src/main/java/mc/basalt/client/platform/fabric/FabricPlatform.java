package mc.basalt.client.platform.fabric;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.platform.Platform;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

public class FabricPlatform implements ClientModInitializer, Platform {
    @Override
    public void onInitializeClient() {
        BasaltClient.init(this);
    }

    @Override
    public String getLoaderName() {
        return "Fabric";
    }

    @Override
    public String getModVersion() {
        return FabricLoader.getInstance().getModContainer(BasaltClient.MOD_ID)
                .map(container -> container.getMetadata().getVersion().getFriendlyString())
                .orElse("dev");
    }

    @Override
    public Path getGameDir() {
        return FabricLoader.getInstance().getGameDir();
    }

    @Override
    public void registerKeyMapping(KeyMapping mapping) {
        KeyBindingHelper.registerKeyBinding(mapping);
    }

    @Override
    public List<ModInfo> getLoadedMods() {
        return FabricLoader.getInstance().getAllMods().stream()
                .map(container -> {
                    var metadata = container.getMetadata();
                    return new ModInfo(metadata.getId(), metadata.getName(),
                            metadata.getVersion().getFriendlyString(), metadata.getDescription());
                })
                .collect(Collectors.toList());
    }
}
