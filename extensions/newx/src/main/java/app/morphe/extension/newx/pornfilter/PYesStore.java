package app.morphe.extension.newx.pornfilter;

import java.util.concurrent.ConcurrentHashMap;

/** Persistent store of raw model P(yes) values, keyed by {@link CacheKeys}. */
public interface PYesStore {
    /** The cached raw P(yes), or null when this component has not been scanned yet. */
    Double get(String key);

    void put(String key, double pYes);

    /** In-memory implementation (tests, and the process-lifetime layer in front of the persistent store). */
    final class Memory implements PYesStore {
        private final ConcurrentHashMap<String, Double> map = new ConcurrentHashMap<>();

        @Override
        public Double get(String key) {
            return map.get(key);
        }

        @Override
        public void put(String key, double pYes) {
            map.put(key, pYes);
        }

        public int size() {
            return map.size();
        }
    }
}
