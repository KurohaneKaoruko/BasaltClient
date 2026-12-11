package mc.basalt.client.system.modules.movement;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.PacketEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.ModeSetting;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;

public class NoFall extends Module {
    private final ModeSetting mode = new ModeSetting("模式", "Packet", "Packet", "Bucket", "Minecraft");
    private Object owner;
    private Object world;
    private boolean spoofedGround;
    private int glideGraceUntil;

    public NoFall() {
        super("NoFall", "无摔落", "避免摔落伤害；展开鞘翅和滑翔期间保留真实落地状态，兼容各模式。", Category.Movement);
        addSetting(mode);
    }

    @EventHandler
    public void onPacketSend(PacketEvent.Send event) {
        if (!mc.isSameThread() || mc.player == null || mc.getConnection() == null || event.isCancelled()) return;
        if (event.getConnection() != null && event.getConnection() != mc.getConnection().getConnection()) return;
        if (owner != mc.player || world != mc.level) {
            reset();
            owner = mc.player;
            world = mc.level;
        }

        if (event.getPacket() instanceof ServerboundPlayerCommandPacket command
                && command.getAction() == ServerboundPlayerCommandPacket.Action.START_FALL_FLYING
                && !mc.player.onGround()
                && ElytraFlightPolicy.usableWings(mc.player.getItemBySlot(EquipmentSlot.CHEST))) {
            glideGraceUntil = mc.player.tickCount + 10;
            if (spoofedGround) {
                // Restore the server's airborne state BEFORE the start-gliding request. Merely
                // skipping future glide packets cannot undo the last spoofed onGround=true.
                mc.getConnection().send(new ServerboundMovePlayerPacket.PosRot(mc.player.getX(), mc.player.getY(),
                        mc.player.getZ(), mc.player.getYRot(), mc.player.getXRot(), false));
            }
            spoofedGround = false;
            return;
        }

        if (event.getPacket() instanceof ServerboundMovePlayerPacket packet) {
            if (mc.player.isFallFlying() || mc.player.tickCount < glideGraceUntil) {
                spoofedGround = false;
                return;
            }
            boolean grounded = packet.isOnGround();
            switch (mode.get()) {
                case "Packet" -> packet.onGround = true;
                case "Bucket" -> {
                    // 仅在即将落地时标记 onGround
                    if (mc.player.fallDistance > 3.0f) {
                        packet.onGround = true;
                    }
                }
                case "Minecraft" -> {
                    // 模拟原版：仅在水/蛛网/梯子中标记
                    if (mc.player.isInWater() || mc.player.onClimbable()
                        || mc.level.getBlockState(mc.player.blockPosition()).is(net.minecraft.tags.BlockTags.WOOL)) {
                        packet.onGround = true;
                    }
                }
            }
            spoofedGround = !grounded && packet.isOnGround();
        }
    }

    @Override public void onEnable() { reset(); }
    @Override public void onDisable() { reset(); }

    private void reset() {
        owner = null;
        world = null;
        spoofedGround = false;
        glideGraceUntil = 0;
    }
}
