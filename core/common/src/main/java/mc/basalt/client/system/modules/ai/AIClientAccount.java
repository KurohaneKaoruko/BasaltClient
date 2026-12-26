package mc.basalt.client.system.modules.ai;

import net.minecraft.client.Minecraft;

/** The integrated-world account uses the same client actions as multiplayer accounts. */
final class AIClientAccount {
    private AIClientAccount() { }

    static AIActor attach(Minecraft client, double radius) {
        var player = client.player;
        var level = client.level;
        var gameMode = client.gameMode;
        if (player == null || level == null || gameMode == null) throw new IllegalStateException("请先进入世界。");
        return new FabricAIActor(new FabricAIActor.Context() {
            @Override public boolean ready() { return client.player == player && client.level == level && client.gameMode == gameMode && player.connection.getConnection().isConnected(); }
            @Override public boolean foreground() { return true; }
            @Override public net.minecraft.client.player.LocalPlayer player() { return player; }
            @Override public net.minecraft.client.multiplayer.ClientLevel level() { return level; }
            @Override public net.minecraft.client.multiplayer.MultiPlayerGameMode gameMode() { return gameMode; }
            @Override public void run(Runnable action) { if (client.isSameThread()) action.run(); else client.execute(() -> { if (ready()) action.run(); }); }
        }, client.getUser().getProfileId(), client.getUser().getName(), radius);
    }
}
