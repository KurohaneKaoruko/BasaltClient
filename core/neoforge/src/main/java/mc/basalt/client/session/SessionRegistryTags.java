/* SPDX-License-Identifier: GPL-3.0-only
 * Adapted from Tandem's RegistryTags by releaseofliability (GPL-3.0).
 * Minecraft 1.21.1 uses Registry.bindTags rather than the later PendingTags API.
 */
package mc.basalt.client.session;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class SessionRegistryTags {
    private static SessionRegistryTags installed;
    private final Map<Registry<?>, Entry<?>> entries;

    private record Entry<T>(Registry<T> registry, Map<TagKey<T>, List<Holder<T>>> values) {
        void restore() {
            // Include empty tags left behind by another session so cached Named holders are cleared.
            Map<TagKey<T>, List<Holder<T>>> all = new LinkedHashMap<>();
            registry.getTagNames().forEach(key -> all.put(key, List.of()));
            all.putAll(values);
            registry.bindTags(all);
        }
    }

    private SessionRegistryTags(Map<Registry<?>, Entry<?>> entries) {
        this.entries = entries;
    }

    static SessionRegistryTags capture(RegistryAccess registries) {
        Map<Registry<?>, Entry<?>> entries = new IdentityHashMap<>();
        registries.registries().forEach(entry -> entries.put(entry.value(), snapshot(entry.value())));
        SessionRegistryTags snapshot = new SessionRegistryTags(entries);
        installed = snapshot;
        return snapshot;
    }

    private static <T> Entry<T> snapshot(Registry<T> registry) {
        Map<TagKey<T>, List<Holder<T>>> tags = new LinkedHashMap<>();
        registry.getTags().forEach(pair -> tags.put(pair.getFirst(), pair.getSecond().stream().toList()));
        Entry<?> previous = installed == null ? null : installed.entries.get(registry);
        // Compare once when a tag packet changes the snapshot, not on every background packet/tick.
        if (previous != null && tags.equals(previous.values)) {
            @SuppressWarnings("unchecked") Entry<T> unchanged = (Entry<T>) previous;
            return unchanged;
        }
        return new Entry<>(registry, Collections.unmodifiableMap(tags));
    }

    void bind() {
        if (installed == this) return;
        boolean changed = false;
        for (Map.Entry<Registry<?>, Entry<?>> pair : entries.entrySet()) {
            Entry<?> previous = installed == null ? null : installed.entries.get(pair.getKey());
            if (previous != null && pair.getValue() != previous && !pair.getValue().values.equals(previous.values)) {
                pair.getValue().restore();
                changed = true;
            }
        }
        if (changed) {
            Blocks.rebuildCache();
            AbstractFurnaceBlockEntity.invalidateCache();
        }
        installed = this;
    }

    static void clear() {
        installed = null;
    }
}
