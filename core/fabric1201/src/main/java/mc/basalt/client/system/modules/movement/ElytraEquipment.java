package mc.basalt.client.system.modules.movement;

import net.fabricmc.fabric.api.entity.event.v1.EntityElytraEvents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;

final class ElytraEquipment {
    private ElytraEquipment() { }

    static boolean deploy(net.minecraft.client.player.LocalPlayer player) {
        if (!player.tryToStartFallFlying()) return false;
        player.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket(player,
                net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
        return true;
    }

    static boolean canGlide(LivingEntity player) {
        // Query only. Minecraft ticks the equipment and consumes durability.
        return EntityElytraEvents.ALLOW.invoker().allowElytraFlight(player)
                && (ElytraFlightPolicy.usableWings(player.getItemBySlot(EquipmentSlot.CHEST))
                || EntityElytraEvents.CUSTOM.invoker().useCustomElytra(player, false));
    }
}
