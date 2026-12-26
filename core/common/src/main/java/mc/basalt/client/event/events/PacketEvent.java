package mc.basalt.client.event.events;

import mc.basalt.client.event.Event;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;

public class PacketEvent extends Event {
    private final Packet<?> packet;
    private final Connection connection;

    public PacketEvent(Packet<?> packet) {
        this(packet, null);
    }

    public PacketEvent(Packet<?> packet, Connection connection) {
        this.packet = packet;
        this.connection = connection;
    }

    public Packet<?> getPacket() {
        return packet;
    }

    public Connection getConnection() {
        return connection;
    }

    public static class Send extends PacketEvent {
        public Send(Packet<?> packet) {
            this(packet, null);
        }

        public Send(Packet<?> packet, Connection connection) {
            super(packet, connection);
        }
    }

    public static class Receive extends PacketEvent {
        public Receive(Packet<?> packet) {
            this(packet, null);
        }

        public Receive(Packet<?> packet, Connection connection) {
            super(packet, connection);
        }
    }
}
