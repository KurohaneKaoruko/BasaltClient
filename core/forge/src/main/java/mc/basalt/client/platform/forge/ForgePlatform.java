package mc.basalt.client.platform.forge;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.gui.HudEditorScreen;
import mc.basalt.client.platform.Platform;
import mc.basalt.client.session.SessionManager;
import mc.basalt.client.session.ui.SessionUi;
import mc.basalt.client.system.modules.ai.AIControl;
import mc.basalt.client.ui.hud.HudManager;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

@Mod(ForgePlatform.MOD_ID)
public final class ForgePlatform implements Platform {
    public static final String MOD_ID = "basaltclient";

    public ForgePlatform() {
        if (FMLEnvironment.dist != Dist.CLIENT) {
            return;
        }
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        modEventBus.addListener(this::onRegisterKeyMappings);
        BasaltClient.init(this);
        SessionManager.get().initialize();
        SessionUi.initialize();
        MinecraftForge.EVENT_BUS.addListener(this::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(this::onRenderGuiPost);
    }

    private void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        SessionManager.get().tick();
        SessionUi.tick();
    }

    private void onRenderGuiPost(RenderGuiEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        if (!(client.gui instanceof ForgeGui) || client.options.hideGui
                || client.player == null || client.level == null || client.screen instanceof HudEditorScreen) {
            return;
        }
        // ForgeGui bypasses MixinGui; HudEditorScreen renders its own HUD instead.
        HudManager.get().render(event.getGuiGraphics(), event.getPartialTick());
        AIControl.renderOverlay(event.getGuiGraphics());
    }

    private void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        SessionUi.registerKeys(event::register);
        if (BasaltClient.CLICK_GUI_KEY != null) event.register(BasaltClient.CLICK_GUI_KEY);
        if (BasaltClient.FREECAM_FORWARD_KEY != null) event.register(BasaltClient.FREECAM_FORWARD_KEY);
        if (BasaltClient.FREECAM_BACK_KEY != null) event.register(BasaltClient.FREECAM_BACK_KEY);
        if (BasaltClient.FREECAM_LEFT_KEY != null) event.register(BasaltClient.FREECAM_LEFT_KEY);
        if (BasaltClient.FREECAM_RIGHT_KEY != null) event.register(BasaltClient.FREECAM_RIGHT_KEY);
        if (BasaltClient.FREECAM_UP_KEY != null) event.register(BasaltClient.FREECAM_UP_KEY);
        if (BasaltClient.FREECAM_DOWN_KEY != null) event.register(BasaltClient.FREECAM_DOWN_KEY);
    }

    @Override
    public String getLoaderName() {
        return "Forge";
    }

    @Override
    public String getModVersion() {
        return ForgePlatform.class.getPackage().getImplementationVersion() != null
                ? ForgePlatform.class.getPackage().getImplementationVersion()
                : "dev";
    }

    @Override
    public Path getGameDir() {
        return FMLPaths.GAMEDIR.get();
    }

    @Override
    public void registerKeyMapping(KeyMapping mapping) {
        // Forge key mappings are registered in RegisterKeyMappingsEvent.
    }

    @Override
    public List<ModInfo> getLoadedMods() {
        return ModList.get().getMods().stream()
                .map(mod -> {
                    var info = mod;
                    return new ModInfo(mod.getModId(), info.getDisplayName(),
                            info.getVersion().toString(), info.getDescription());
                })
                .collect(Collectors.toList());
    }
}
