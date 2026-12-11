package mc.basalt.client.system.modules.combat;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.PacketEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.ModeSetting;
import mc.basalt.client.utils.InstantItemUse;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;

public class Criticals extends Module {
    private final ModeSetting mode = new ModeSetting("模式", "Packet", "Packet", "Jump");

    public Criticals() {
        super("Criticals", "暴击辅助", "仅对冷却完成的攻击添加暴击运动包；Jump 模式为后续空中攻击辅助起跳。", Category.Combat);
        addSetting(mode);
    }

    @EventHandler
    public void onPacketSend(PacketEvent.Send event) {
        if (event.isCancelled() || !(event.getPacket() instanceof ServerboundInteractPacket packet)
                || !isAttack(packet) || !InstantItemUse.canInteract(mc)
                || event.getConnection() != null && event.getConnection() != mc.getConnection().getConnection()
                || !mc.player.onGround() || mc.player.isInWater() || mc.player.isInLava()
                || mc.player.onClimbable() || mc.player.isSprinting() || mc.player.isFallFlying()
                || mc.player.getAbilities().flying || mc.player.hasEffect(MobEffects.BLINDNESS)
                || mc.player.getAttackStrengthScale(0.5f) < 1.0f || InstantItemUse.moduleEnabled("NoFall")) return;
        if (mode.get().equals("Packet")) {
            double x = mc.player.getX();
            double y = mc.player.getY();
            double z = mc.player.getZ();
            mc.getConnection().send(new ServerboundMovePlayerPacket.Pos(x, y + 0.0625, z, false));
            mc.getConnection().send(new ServerboundMovePlayerPacket.Pos(x, y, z, false));
        } else if (mode.get().equals("Jump")) {
            mc.player.jumpFromGround();
        }
    }

    /** Vanilla exposes the action visitor on both 1.20.1 and 1.21.1; no packet layout assumptions. */
    public static boolean isAttack(ServerboundInteractPacket packet) {
        boolean[] attack = {false};
        packet.dispatch(new ServerboundInteractPacket.Handler() {
            @Override public void onInteraction(InteractionHand hand) { }
            @Override public void onInteraction(InteractionHand hand, Vec3 location) { }
            @Override public void onAttack() { attack[0] = true; }
        });
        return attack[0];
    }
}
