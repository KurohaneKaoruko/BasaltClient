package mc.basalt.addons.tfc.platform;

import java.util.List;
import mc.basalt.addons.tfc.AutoSmith;
import mc.basalt.addons.tfc.KnappingHelper;
import mc.basalt.client.system.modules.Modules;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@Mod(value = "basalttfc", dist = Dist.CLIENT)
public final class TFCNeoForge {
    public TFCNeoForge(IEventBus bus) { bus.addListener(this::setup); }
    private void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            mc.basalt.addons.tfc.TFCOres.register();
            mc.basalt.addons.tfc.station.TFCStations.register();
            KnappingHelper knapping = new KnappingHelper(new NeoForgeKnappingAccess());
            Modules.get().addAddon("basalttfc", "群峦传说", "TerraFirmaCraft", List.of(new AutoSmith(new NeoForgeAnvilAccess()), knapping));
            NeoForgeKnappingEvents.install(knapping);
        });
    }
}
