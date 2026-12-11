package mc.basalt.client.system.modules.player;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.PacketEvent;
import mc.basalt.client.event.events.TickEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;

public class AntiHunger extends Module {
    private LocalPlayer owner;
    private ClientLevel world;
    private boolean hidden;

    public AntiHunger() {
        super("AntiHunger", "防饥饿", "隐藏疾跑开始状态以降低原版疾跑消耗；保留本地移动，关闭时恢复状态。", Category.Player);
    }

    @Override
    public void onEnable() {
        owner = null;
        world = null;
        hidden = false;
        synchronizeSprint();
    }

    @Override
    public void onDisable() {
        if (mc.isSameThread() && hidden && mc.player == owner && mc.level == world
                && mc.getConnection() != null && owner.isSprinting()) {
            mc.getConnection().send(new ServerboundPlayerCommandPacket(owner, ServerboundPlayerCommandPacket.Action.START_SPRINTING));
        }
        owner = null;
        world = null;
        hidden = false;
    }

    @EventHandler
    public void onTick(TickEvent.Pre event) {
        synchronizeSprint();
    }

    private void synchronizeSprint() {
        if (!mc.isSameThread() || mc.player == null || mc.level == null || mc.getConnection() == null) return;
        if (owner != mc.player || world != mc.level) {
            owner = mc.player;
            world = mc.level;
            hidden = false;
        }
        if (!hidden) {
            mc.getConnection().send(new ServerboundPlayerCommandPacket(owner, ServerboundPlayerCommandPacket.Action.STOP_SPRINTING));
            hidden = true;
        }
    }

    @EventHandler
    public void onPacketSend(PacketEvent.Send event) {
        if (!mc.isSameThread() || mc.player == null || mc.getConnection() == null) return;
        if (event.getConnection() != null && event.getConnection() != mc.getConnection().getConnection()) return;
        // A STOP must always get through, including the initial correction and vanilla cleanup.
        if (event.getPacket() instanceof ServerboundPlayerCommandPacket packet
                && packet.getAction() == ServerboundPlayerCommandPacket.Action.START_SPRINTING) event.cancel();
    }
}
