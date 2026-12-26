package mc.basalt.client.system.modules.movement;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;

final class ElytraEquipment {
    private static final java.lang.reflect.Method CAELUS_FLIGHT = caelusFlight();
    private static boolean bridgeFailed;
    private ElytraEquipment() { }

    static boolean deploy(net.minecraft.client.player.LocalPlayer player) {
        if (CAELUS_FLIGHT != null) {
            if (bridgeFailed) return false;
            try {
                // Use exactly Caelus's normal LocalPlayer start check, including DENY and its C2S packet.
                boolean allowVanilla = (boolean) CAELUS_FLIGHT.invoke(null);
                if (player.isFallFlying()) return true;
                if (!allowVanilla) return false;
            } catch (ReflectiveOperationException | LinkageError failure) {
                bridgeFailed = true;
                mc.basalt.client.BasaltClient.LOG.warn("Optional accessory flight start hook failed ({}); use the mod's manual flight control.", failure.getClass().getSimpleName());
                return false;
            }
        }
        if (!player.tryToStartFallFlying()) return false;
        player.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket(player,
                net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
        return true;
    }

    private static java.lang.reflect.Method caelusFlight() {
        try { return Class.forName("top.theillusivec4.caelus.mixin.util.ClientMixinHooks").getMethod("checkFlight"); }
        catch (ClassNotFoundException | NoSuchMethodException | LinkageError unavailable) { return null; }
    }

    static boolean canGlide(LivingEntity player) {
        return player.getItemBySlot(EquipmentSlot.CHEST).canElytraFly(player);
    }
}
