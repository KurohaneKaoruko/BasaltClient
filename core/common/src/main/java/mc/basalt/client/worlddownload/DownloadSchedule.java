package mc.basalt.client.worlddownload;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;

/** Uses monotonic milliseconds, including when the server freezes or changes its world time. */
public final class DownloadSchedule {
    private final LinkedHashSet<Long> loaded = new LinkedHashSet<>();
    private final LinkedHashSet<Long> fresh = new LinkedHashSet<>();
    private final Map<Long, Long> saved = new LinkedHashMap<>(256, 0.75f, true);

    public void load(long key) {
        loaded.add(key);
        if (!saved.containsKey(key)) fresh.add(key);
    }
    public void unload(long key) { loaded.remove(key); fresh.remove(key); }

    public Long next(long now, long interval) {
        if (!fresh.isEmpty()) return fresh.iterator().next();
        for (long key : loaded) {
            Long previous = saved.get(key);
            if (previous == null || now - previous >= interval) return key;
        }
        return null;
    }

    public void saved(long key, long now) {
        saved.put(key, now);
        fresh.remove(key);
        loaded.remove(key);
        loaded.add(key);
        if (saved.size() > 65536) {
            Iterator<Long> oldest = saved.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
    }
}
