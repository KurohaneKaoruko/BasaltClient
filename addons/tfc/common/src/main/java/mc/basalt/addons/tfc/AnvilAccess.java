package mc.basalt.addons.tfc;

import mc.basalt.addons.tfc.forge.ForgeAction;
import mc.basalt.addons.tfc.forge.ForgeSnapshot;
import net.minecraft.client.Minecraft;

public interface AnvilAccess {
    record Observation(ForgeSnapshot state, String status) { }
    Observation observe(Minecraft client);
    void send(ForgeAction action);
}
