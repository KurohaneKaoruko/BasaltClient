package mc.basalt.client.platform.neoforge;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.platform.Platform;
import mc.basalt.client.session.SessionManager;
import mc.basalt.client.session.ui.SessionUi;
import net.minecraft.client.KeyMapping;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

@Mod(NeoForgePlatform.MOD_ID)
public class NeoForgePlatform implements Platform {
    public static final String MOD_ID = "basaltclient";

    public NeoForgePlatform(IEventBus modEventBus) {
        // 仅物理客户端初始化（专用服务器不加载客户端类）
        if (FMLEnvironment.dist != Dist.CLIENT) {
            return;
        }
        modEventBus.addListener(this::onRegisterKeyMappings);
        BasaltClient.init(this);
        SessionManager.get().initialize();
        SessionUi.initialize();
        NeoForge.EVENT_BUS.addListener(this::onClientTick);
    }

    private void onClientTick(ClientTickEvent.Post event) {
        SessionManager.get().tick();
        SessionUi.tick();
    }

    private void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        SessionUi.registerKeys(event::register);
        if (BasaltClient.CLICK_GUI_KEY != null) {
            event.register(BasaltClient.CLICK_GUI_KEY);
        }
        if (BasaltClient.FREECAM_FORWARD_KEY != null) event.register(BasaltClient.FREECAM_FORWARD_KEY);
        if (BasaltClient.FREECAM_BACK_KEY != null) event.register(BasaltClient.FREECAM_BACK_KEY);
        if (BasaltClient.FREECAM_LEFT_KEY != null) event.register(BasaltClient.FREECAM_LEFT_KEY);
        if (BasaltClient.FREECAM_RIGHT_KEY != null) event.register(BasaltClient.FREECAM_RIGHT_KEY);
        if (BasaltClient.FREECAM_UP_KEY != null) event.register(BasaltClient.FREECAM_UP_KEY);
        if (BasaltClient.FREECAM_DOWN_KEY != null) event.register(BasaltClient.FREECAM_DOWN_KEY);
    }

    @Override
    public String getLoaderName() {
        return "NeoForge";
    }

    @Override
    public String getModVersion() {
        return BasaltClient.class.getPackage().getImplementationVersion() != null
                ? BasaltClient.class.getPackage().getImplementationVersion()
                : "dev";
    }

    @Override
    public Path getGameDir() {
        return FMLPaths.GAMEDIR.get();
    }

    @Override
    public void registerKeyMapping(KeyMapping mapping) {
        // 注册统一在 RegisterKeyMappingsEvent 中完成
    }

    @Override
    public List<ModInfo> getLoadedMods() {
        return ModList.get().getMods().stream()
                .map(mod -> new ModInfo(mod.getModId(), mod.getDisplayName(),
                        mod.getVersion().toString(), mod.getDescription()))
                .collect(Collectors.toList());
    }

    @Override
    public void saveDownloadedChunkData(net.minecraft.world.level.chunk.LevelChunk chunk,
                                        net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.nbt.CompoundTag tag) {
        var attachments = chunk.writeAttachmentsToNBT(level.registryAccess());
        if (attachments != null) tag.put(net.neoforged.neoforge.attachment.AttachmentHolder.ATTACHMENTS_NBT_KEY, attachments);
        var lights = chunk.getAuxLightManager(chunk.getPos()).serializeNBT(level.registryAccess());
        if (lights != null) tag.put(net.neoforged.neoforge.common.world.LevelChunkAuxiliaryLightManager.LIGHT_NBT_KEY, lights);
    }
}
