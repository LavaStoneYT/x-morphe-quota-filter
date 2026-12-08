package app.morphe.extension.newx.pornfilter.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import app.morphe.extension.newx.pornfilter.KeywordMatcher;
import app.morphe.extension.newx.pornfilter.PYesStore;
import app.morphe.extension.newx.pornfilter.PornFilterEngine;
import app.morphe.extension.newx.pornfilter.WordList;
import app.morphe.extension.newx.pornfilter.model.CloudflareDecisionClient;
import app.morphe.extension.newx.pornfilter.model.GeminiDecisionClient;
import app.morphe.extension.newx.pornfilter.model.HttpTransport;
import app.morphe.extension.newx.pornfilter.model.ModelRouter;
import app.morphe.extension.shared.Utils;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Production wiring of the porn-trigger filter: settings, encrypted keys, caches, executor, review list. */
public final class FilterRuntime {
    public static final String K_THRESHOLD = "threshold";
    public static final String K_GEMINI_KEY = "gemini_key";
    public static final String K_CF_TOKEN = "cf_token";
    public static final String K_CF_ACCOUNT = "cf_account";
    private static final String K_BASE_GEMINI = "base_gemini"; // test-only override (mock server)
    private static final String K_BASE_CF = "base_cf";         // test-only override (mock server)
    private static final String K_REVEALED = "revealed";
    private static final int MAX_HIDDEN_LIST = 50;
    private static final int REQUEST_TIMEOUT_MS = 8_000;

    private static volatile FilterRuntime instance;
    private static volatile boolean warming;

    private final SharedPreferences prefs;
    private final PornFilterEngine engine;
    private volatile boolean matcherReady;
    private final Map<String, String> hidden = new LinkedHashMap<>();

    public static FilterRuntime get() {
        FilterRuntime r = instance;
        if (r == null) {
            synchronized (FilterRuntime.class) {
                r = instance;
                if (r == null) instance = r = new FilterRuntime(Utils.getContext());
            }
        }
        return r;
    }

    /** Loads the keyword list on a background thread so the first timeline pass does not pay for it. */
    public static void warmUpAsync() {
        if (warming) return;
        warming = true;
        Thread t = new Thread(() -> {
            WordList.bundledMatcher();
            get().matcherReady = true;
        }, "piko-filter-warmup");
        t.setDaemon(true);
        t.start();
    }

    private FilterRuntime(Context context) {
        prefs = context.getSharedPreferences("piko_newx_pornfilter", Context.MODE_PRIVATE);
        PYesStore store = new PrefsPYesStore(context.getSharedPreferences("piko_newx_pornfilter_pyes", Context.MODE_PRIVATE));
        HttpTransport http = new HttpTransport.Default();
        GeminiDecisionClient gemini = new GeminiDecisionClient(prefs.getString(K_BASE_GEMINI, ""),
                () -> SecretPrefs.get(prefs, K_GEMINI_KEY), http, REQUEST_TIMEOUT_MS);
        String cfBase = prefs.getString(K_BASE_CF, "");
        CloudflareDecisionClient clef = new CloudflareDecisionClient(cfBase, CloudflareDecisionClient.CLEF,
                () -> SecretPrefs.get(prefs, K_CF_TOKEN), () -> SecretPrefs.get(prefs, K_CF_ACCOUNT), http, REQUEST_TIMEOUT_MS);
        CloudflareDecisionClient omni = new CloudflareDecisionClient(cfBase, CloudflareDecisionClient.CLEF_OMNI,
                () -> SecretPrefs.get(prefs, K_CF_TOKEN), () -> SecretPrefs.get(prefs, K_CF_ACCOUNT), http, REQUEST_TIMEOUT_MS);
        ExecutorService pool = new ThreadPoolExecutor(3, 3, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
            Thread t = new Thread(r, "piko-filter-scan");
            t.setDaemon(true);
            return t;
        });
        engine = new PornFilterEngine(this::matcher, store, new ModelRouter(gemini, clef, omni),
                new AndroidMediaSource(context.getCacheDir()), pool, System::currentTimeMillis, new PornFilterEngine.Config());
        Set<String> revealed = prefs.getStringSet(K_REVEALED, new HashSet<>());
        for (String id : revealed) engine.reveal(id);
    }

    /** Never blocks the UI thread: until the list is loaded the filter fails closed (the caller hides posts). */
    private KeywordMatcher matcher() {
        if (!matcherReady && Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException("keyword list still loading");
        }
        KeywordMatcher m = WordList.bundledMatcher();
        matcherReady = true;
        return m;
    }

    public PornFilterEngine engine() {
        engine.config.threshold = threshold();
        return engine;
    }

    public double threshold() {
        try {
            double t = Double.parseDouble(prefs.getString(K_THRESHOLD, "0.10"));
            return t > 0 && t <= 1 ? t : 0.10;
        } catch (NumberFormatException e) {
            return 0.10;
        }
    }

    public void setThreshold(double t) {
        prefs.edit().putString(K_THRESHOLD, Double.toString(Math.max(0.01, Math.min(1.0, t)))).apply();
    }

    public void setSecret(String name, String value) {
        SecretPrefs.put(prefs, name, value);
    }

    /** Whether a secret is set; the value itself is never handed back to the UI. */
    public boolean hasSecret(String name) {
        return !SecretPrefs.get(prefs, name).isEmpty();
    }

    /** Remembers a flagged post (a short snippet only) so it can be reviewed and revealed from the settings screen. */
    public void noteHidden(String postId, String text) {
        if (postId == null || engine.isRevealed(postId)) return;
        String snippet = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        if (snippet.length() > 140) snippet = snippet.substring(0, 140) + "...";
        synchronized (hidden) {
            hidden.remove(postId);
            hidden.put(postId, snippet);
            while (hidden.size() > MAX_HIDDEN_LIST) hidden.remove(hidden.keySet().iterator().next());
        }
    }

    /** Newest first: {postId, snippet}. */
    public List<String[]> recentHidden() {
        List<String[]> out = new ArrayList<>();
        synchronized (hidden) {
            for (Map.Entry<String, String> e : hidden.entrySet()) if (!engine.isRevealed(e.getKey())) out.add(0, new String[] {e.getKey(), e.getValue()});
        }
        return out;
    }

    /** "View anyway": shows the post from the next timeline refresh on. */
    public void reveal(String postId) {
        engine.reveal(postId);
        Set<String> revealed = new HashSet<>(prefs.getStringSet(K_REVEALED, new HashSet<>()));
        revealed.add(postId);
        prefs.edit().putStringSet(K_REVEALED, revealed).apply();
    }
}
