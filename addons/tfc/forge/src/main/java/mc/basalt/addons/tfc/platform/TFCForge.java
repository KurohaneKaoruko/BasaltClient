package mc.basalt.addons.tfc.platform;

import java.util.List;
import mc.basalt.addons.tfc.AutoSmith;
import mc.basalt.addons.tfc.KnappingHelper;
import mc.basalt.client.system.modules.Modules;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;

@Mod("basalttfc")
public final class TFCForge {
    public TFCForge() {
        if (FMLEnvironment.dist == Dist.CLIENT) FMLJavaModLoadingContext.get().getModEventBus().addListener(this::setup);
    }
    private void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            mc.basalt.addons.tfc.TFCOres.register();
            mc.basalt.addons.tfc.station.TFCStations.register();
            KnappingHelper knapping = new KnappingHelper(new ForgeKnappingAccess());
            Modules.get().addAddon("basalttfc", "群峦传说", "TerraFirmaCraft", List.of(new AutoSmith(new ForgeAnvilAccess()), knapping));
            ForgeKnappingEvents.install(knapping);
        });
    }
}
