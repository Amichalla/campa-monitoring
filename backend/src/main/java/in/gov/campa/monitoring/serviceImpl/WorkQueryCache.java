package in.gov.campa.monitoring.serviceImpl;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import org.springframework.stereotype.Component;

/**
 * Results of aggregate queries over campa_work (~2.6 lakh rows, each a full table scan). The table only changes when a
 * PARIVESH sync writes rows, so results are kept until {@link #invalidate()} is called after a write. The TTL covers
 * writes made by another app instance sharing the database.
 */
@Component
public class WorkQueryCache {
    private static final long TTL_MS = 15 * 60_000L;
    private static final int MAX_ENTRIES = 500;

    private record Entry(long version, long at, Object value) {}

    private final AtomicLong version = new AtomicLong();
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();

    /** Changes whenever works are written; usable as a cheap cache signature by other caches. */
    public long version() {
        return version.get();
    }

    public void invalidate() {
        version.incrementAndGet();
        entries.clear();
    }

    @SuppressWarnings("unchecked")
    public <T> T get(String key, Supplier<T> loader) {
        long v = version.get();
        long now = System.currentTimeMillis();
        Entry e = entries.get(key);
        if (e != null && e.version() == v && now - e.at() < TTL_MS) return (T) e.value();
        T value = loader.get();
        if (entries.size() >= MAX_ENTRIES) entries.entrySet().removeIf(x -> x.getValue().version() != v || now - x.getValue().at() >= TTL_MS);
        if (entries.size() < MAX_ENTRIES && version.get() == v) entries.put(key, new Entry(v, now, value));
        return value;
    }
}
