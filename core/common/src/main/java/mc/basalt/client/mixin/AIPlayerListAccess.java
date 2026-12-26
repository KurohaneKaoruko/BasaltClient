package mc.basalt.client.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;
import java.util.UUID;

@Mixin(PlayerList.class)
public interface AIPlayerListAccess {
    @Accessor("players") java.util.List<ServerPlayer> basalt$aiPlayers();
    @Accessor("playersByUUID") Map<UUID, ServerPlayer> basalt$aiPlayersByUuid();
}
