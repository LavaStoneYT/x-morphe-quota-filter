package app.morphe.extension.newx.quota;

import java.util.HashMap;
import java.util.Map;

/** Persistence for the daily counters: a count plus the local date it belongs to, per surface. */
public interface QuotaStore {
    /** ISO local date (yyyy-MM-dd) the stored count belongs to, or null. */
    String date(Surface s);

    int count(Surface s);

    void set(Surface s, String isoDate, int count);

    /** Local date the Home end-card animation last played, or null. */
    String animationDate();

    void setAnimationDate(String isoDate);

    final class Memory implements QuotaStore {
        private final Map<Surface, String> dates = new HashMap<>();
        private final Map<Surface, Integer> counts = new HashMap<>();
        private String animation;

        @Override public synchronized String date(Surface s) { return dates.get(s); }
        @Override public synchronized int count(Surface s) { return counts.getOrDefault(s, 0); }
        @Override public synchronized void set(Surface s, String isoDate, int count) { dates.put(s, isoDate); counts.put(s, count); }
        @Override public synchronized String animationDate() { return animation; }
        @Override public synchronized void setAnimationDate(String isoDate) { animation = isoDate; }
    }
}
