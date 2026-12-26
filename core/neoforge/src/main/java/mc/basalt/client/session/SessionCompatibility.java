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

    synchronized void sawServerPack(Connection connection) {
        serverPacks.put(connection, true);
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
            // Background logins may be admitted in parallel. A connection without a
            // snapshot has not received its tag packet yet; let whichever packet arrives
            // first establish the baseline and compare every later complete snapshot.
            if (previous != null && !previous.equals(snapshot)) return false;
        }
        tags.put(connection, Map.copyOf(snapshot));
        return true;
    }

    synchronized boolean sameSharedTags(Connection connection, Connection foreground) {
        var installed = tags.get(foreground);
        return installed != null && installed.equals(tags.get(connection));
    }

    synchronized void remove(Connection connection) {
        tags.remove(connection);
        serverPacks.remove(connection);
    }
}
