package mc.basalt.client.system.modules.ai;

import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;

/** Supplies loader channel attributes in memory and discards packets without opening a socket. */
final class AIPlayerConnection extends Connection {
    private final io.netty.channel.embedded.EmbeddedChannel localChannel;
    AIPlayerConnection() {
        super(PacketFlow.SERVERBOUND);
        localChannel = new io.netty.channel.embedded.EmbeddedChannel(this);
    }
    void close() { localChannel.finishAndReleaseAll(); }
    @Override public void send(Packet<?> packet) { }
    @Override public void send(Packet<?> packet, PacketSendListener listener) { }
    @Override public void send(Packet<?> packet, PacketSendListener listener, boolean flush) { }
    @Override public void flushChannel() { }
    @Override public boolean isConnected() { return true; }
    @Override public boolean isMemoryConnection() { return true; }
    @Override public void disconnect(Component reason) { }
}
