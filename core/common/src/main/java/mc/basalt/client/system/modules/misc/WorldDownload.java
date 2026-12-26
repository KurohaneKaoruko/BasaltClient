package mc.basalt.client.system.modules.misc;

import mc.basalt.client.event.annotations.EventHandler;
import mc.basalt.client.event.events.PacketEvent;
import mc.basalt.client.system.modules.Category;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.DoubleSetting;
import mc.basalt.client.system.settings.StringSetting;
import mc.basalt.client.worlddownload.WorldDownloadService;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;

public final class WorldDownload extends Module {
    public final StringSetting worldName = new StringSetting("存档名称 / World name", "服务器下载");
    public final DoubleSetting updateInterval = new DoubleSetting("区块更新间隔秒 / Chunk update seconds", 30, 1, 600, 1);
    public final DoubleSetting chunksPerTick = new DoubleSetting("每刻保存区块 / Chunks per tick", 2, 1, 16, 1);
    public final DoubleSetting playerInterval = new DoubleSetting("玩家保存间隔秒 / Player save seconds", 5, 1, 60, 1);
    public final BooleanSetting entities = new BooleanSetting("保存实体 / Save entities", true);
    public final BooleanSetting players = new BooleanSetting("保存玩家数据 / Save player data", true);
    public final BooleanSetting containers = new BooleanSetting("保存已打开容器 / Save opened containers", true);

    public WorldDownload() {
        super("WorldDownload", "世界下载", "持续保存服务器已发送的区块、模组数据及玩家状态，关闭后可在单人游戏打开；需相同模组。", Category.Misc);
        addSetting(worldName);
        addSetting(updateInterval);
        addSetting(chunksPerTick);
        addSetting(playerInterval);
        addSetting(entities);
        addSetting(players);
        addSetting(containers);
    }

    @Override public void onDisable() { WorldDownloadService.stop(); }

    @EventHandler
    public void onPacket(PacketEvent.Send event) {
        if (!event.isCancelled() && event.getPacket() instanceof ServerboundUseItemOnPacket packet) {
            WorldDownloadService.interacted(packet.getHitResult().getBlockPos());
        }
    }
}
