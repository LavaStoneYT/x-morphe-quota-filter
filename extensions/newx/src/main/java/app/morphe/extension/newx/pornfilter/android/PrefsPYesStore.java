package app.morphe.extension.newx.pornfilter.android;

import android.content.SharedPreferences;
import app.morphe.extension.newx.pornfilter.PYesStore;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Persistent raw-P(yes) cache: an in-memory map in front of SharedPreferences, pruned when it grows large. */
final class PrefsPYesStore implements PYesStore {
    private static final int MAX_ENTRIES = 20_000;
    private final SharedPreferences prefs;
    private final ConcurrentHashMap<String, Double> memory = new ConcurrentHashMap<>();

    PrefsPYesStore(SharedPreferences prefs) {
        this.prefs = prefs;
        for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
            if (e.getValue() instanceof Float) memory.put(e.getKey(), ((Float) e.getValue()).doubleValue());
        }
    }

    @Override
    public Double get(String key) {
        return memory.get(key);
    }

    @Override
    public void put(String key, double pYes) {
        if (memory.size() >= MAX_ENTRIES) {
            memory.clear();
            prefs.edit().clear().apply();
        }
        memory.put(key, pYes);
        prefs.edit().putFloat(key, (float) pYes).apply();
    }
}
