/* SPDX-License-Identifier: GPL-3.0-only */
package mc.basalt.client.session;

import mc.basalt.client.mixin.session.NetworkTagSessionAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Reject shared-registry hazards before configuration applies them to global holders or caches. */
final class SessionCompatibility {
    private final Map<Connection, Map<String, Map<String, List<Integer>>>> tags = new WeakHashMap<>();
    private final Map<Connection, Boolean> customPayloads = new WeakHashMap<>();
    private final Map<Connection, Boolean> serverPacks = new WeakHashMap<>();
    private int admissions;

    synchronized void reserveAdmission() {
        admissions++;
    }

    synchronized void releaseAdmission() {
        if (admissions > 0) admissions--;
    }

    synchronized boolean admitting() {
        return admissions > 0;
    }

    synchronized void sawCustomPayload(Connection connection) {
        customPayloads.put(connection, true);
    }

    synchronized void sawServerPack(Connection connection) {
        serverPacks.put(connection, true);
    }

    synchronized boolean hasCustomPayloads(Connection connection) {
        return customPayloads.containsKey(connection);
    }

    synchronized boolean hasServerPacks(Connection connection) {
        return serverPacks.containsKey(connection);
    }

    synchronized boolean observeTags(Connection connection, ClientboundUpdateTagsPacket packet,
                                     Iterable<Connection> otherConnections) {
        Map<String, Map<String, List<Integer>>> snapshot = new HashMap<>();
        // TagCollector clears shared registries even when their entry is omitted. Normalize
        // omissions to empty maps so every shared registry participates in the comparison.
        BuiltInRegistries.REGISTRY.keySet().forEach(registry -> snapshot.put(registry.toString(), Map.of()));
        packet.getTags().forEach((registry, payload) -> {
            if (!BuiltInRegistries.REGISTRY.containsKey(registry.location())) return;
            Map<String, List<Integer>> values = new HashMap<>();
            ((NetworkTagSessionAccess) (Object) payload).basalt$sessionsTags().forEach((tag, ids) ->
                    values.put(tag.toString(), List.copyOf(ids)));
            snapshot.put(registry.location().toString(), Map.copyOf(values));
        });
        for (Connection other : otherConnections) {
            if (other == connection) continue;
            Map<String, Map<String, List<Integer>>> previous = tags.get(other);
            // A sole connection may establish its first baseline; another live connection
            // must already have an identical complete baseline before these tags can apply.
            if (previous == null || !previous.equals(snapshot)) return false;
        }
        tags.put(connection, Map.copyOf(snapshot));
        return true;
    }

    synchronized void remove(Connection connection) {
        tags.remove(connection);
        customPayloads.remove(connection);
        serverPacks.remove(connection);
    }
}
