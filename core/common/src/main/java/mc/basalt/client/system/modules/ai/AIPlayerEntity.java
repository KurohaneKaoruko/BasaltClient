package mc.basalt.client.system.modules.ai;

import com.mojang.authlib.GameProfile;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** A real integrated-server player whose physics are ticked locally instead of by a client socket. */
final class AIPlayerEntity extends ServerPlayer {
    final AIPlayerConnection localConnection = new AIPlayerConnection();
    private final AIPlayerActor actor;

    AIPlayerEntity(MinecraftServer server, ServerLevel level, GameProfile profile, AIPlayerActor actor) {
        super(server, level, profile, ClientInformation.createDefault());
        this.actor = actor;
    }

    @Override public void tick() {
        super.tick();
        actor.beforeTick(this);
        super.doTick();
        if (!isRemoved()) {
            serverLevel().getChunkSource().move(this);
            connection.resetPosition();
            actor.afterTick(this);
        }
    }
}
