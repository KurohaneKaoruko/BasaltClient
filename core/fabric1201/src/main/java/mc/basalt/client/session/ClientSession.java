/* SPDX-License-Identifier: GPL-3.0-only
 * Adapted from Tandem's Session by releaseofliability (GPL-3.0).
 */
package mc.basalt.client.session;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.HitResult;
import net.fabricmc.fabric.impl.networking.client.ClientPlayNetworkAddon;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

final class ClientSession {
    final UUID id = UUID.randomUUID();
    final SessionIdentity identity;
    final Gui gui;
    final ServerData server;
    final SessionRenderContext render;
    final Input idleInput = new Input();
    mc.basalt.client.system.modules.ai.FabricAIActor aiActor;
    final AtomicBoolean disconnectQueued = new AtomicBoolean();
    volatile Connection connection;
    ClientHandshakePacketListenerImpl loginListener;
    volatile boolean closed;
    volatile String state = "Connecting";
    volatile String disconnectReason = "Disconnected";
    ClientLevel level;
    LocalPlayer player;
    MultiPlayerGameMode gameMode;
    Entity camera;
    Entity crosshair;
    HitResult hitResult;
    Screen screen;
    Screen connectingScreen;
    SessionRegistryTags tags;
    ClientPlayNetworkAddon playAddon;
    int viewDistance = 3;
    long connectStarted = System.nanoTime();
    UUID switchFrom;
    CompletableFuture<UUID> joinCompletion;
    long firstPositionAt;
    boolean receivedPlayerState;
    long nextSimulation;

    ClientSession(SessionIdentity identity, Gui gui, ServerData server, SessionRenderContext render) {
        this.identity = identity;
        this.gui = gui;
        this.server = server;
        this.render = render;
    }

    boolean ready() {
        if (closed || disconnectQueued.get() || player == null || level == null || connection == null || !connection.isConnected()) return false;
        if (connection.getPacketListener() != player.connection) return false;
        // Spawn chunks and the initial teleport can precede a rejection from a server login hook.
        // Health/XP normally arrive on the first server player tick. Some servers omit both.
        if (joinCompletion != null && (firstPositionAt == 0 || !receivedPlayerState
                && System.nanoTime() - firstPositionAt < TimeUnit.SECONDS.toNanos(2))) return false;
        return level.hasChunkAt(player.blockPosition());
    }
}
