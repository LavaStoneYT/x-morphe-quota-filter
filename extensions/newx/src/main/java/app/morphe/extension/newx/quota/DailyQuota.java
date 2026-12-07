package app.morphe.extension.newx.quota;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Per-surface daily counters. The count and the local date it belongs to are persisted; on EVERY read the stored
 * date is compared with today's local date and the count resets when they differ (no timers, so it also resets
 * correctly after the device clock or time zone changes). A post counts at most once per day in a session.
 */
public final class DailyQuota {
    private final QuotaStore store;
    private final Supplier<String> todayIso;
    private final Map<Surface, Set<String>> counted = new EnumMap<>(Surface.class);
    private final Map<Surface, String> countedDate = new EnumMap<>(Surface.class);

    public DailyQuota(QuotaStore store, Supplier<String> todayIso) {
        this.store = store;
        this.todayIso = todayIso;
    }

    public String today() {
        return todayIso.get();
    }

    /** Posts counted so far today on this surface; resets the stored counter when the local date has changed. */
    public synchronized int count(Surface s) {
        String today = todayIso.get();
        if (!today.equals(store.date(s))) store.set(s, today, 0);
        return store.count(s);
    }

    /** Counts a post once per day per surface; returns whether it was newly counted. */
    public synchronized boolean record(Surface s, String postId) {
        int current = count(s); // performs the date reset first
        String today = todayIso.get();
        if (!today.equals(countedDate.get(s))) {
            counted.put(s, new HashSet<>());
            countedDate.put(s, today);
        }
        if (!counted.get(s).add(postId)) return false;
        store.set(s, today, current + 1);
        return true;
    }

    public synchronized boolean reached(Surface s, int quota) {
        return quota > 0 && count(s) >= quota;
    }
}
