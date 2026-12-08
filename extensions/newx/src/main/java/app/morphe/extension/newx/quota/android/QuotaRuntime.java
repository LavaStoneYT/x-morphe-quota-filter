package app.morphe.extension.newx.quota.android;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import app.morphe.extension.newx.quota.DailyQuota;
import app.morphe.extension.newx.quota.EndCardPolicy;
import app.morphe.extension.newx.quota.QuotaStore;
import app.morphe.extension.newx.quota.QuotaWindow;
import app.morphe.extension.newx.quota.Surface;
import app.morphe.extension.newx.utils.NewXUtils;
import app.morphe.extension.shared.Utils;
import java.time.LocalDate;

/** Production wiring of the daily quota: persisted counters, per-surface limits, and the end-card overlay. */
public final class QuotaRuntime {
    private static volatile QuotaRuntime instance;

    private final SharedPreferences prefs;
    private final QuotaStore store;
    private final DailyQuota daily;
    private final QuotaWindow window;
    private final EndCardPolicy policy;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Surface showing;

    public static QuotaRuntime get() {
        QuotaRuntime r = instance;
        if (r == null) {
            synchronized (QuotaRuntime.class) {
                r = instance;
                if (r == null) instance = r = new QuotaRuntime(Utils.getContext());
            }
        }
        return r;
    }

    private QuotaRuntime(Context context) {
        prefs = context.getSharedPreferences("piko_newx_quota", Context.MODE_PRIVATE);
        store = new PrefsStore(prefs);
        daily = new DailyQuota(store, () -> LocalDate.now().toString()); // local date, compared on every read
        window = new QuotaWindow(daily, QuotaWindow.DEFAULT_STEP);
        policy = new EndCardPolicy(store, daily);
    }

    public QuotaWindow window() {
        return window;
    }

    /** Posts per day for the surface; 0 means off. */
    public int quotaFor(Surface s) {
        return Math.max(0, prefs.getInt(key(s), 0));
    }

    public void setQuota(Surface s, int posts) {
        prefs.edit().putInt(key(s), Math.max(0, posts)).apply();
    }

    public int countToday(Surface s) {
        return daily.count(s);
    }

    private static String key(Surface s) {
        return s == Surface.HOME ? "quota_home" : "quota_search";
    }

    /** Shows or hides the end card; always executed on the main thread. */
    public void endCard(Surface surface, boolean show) {
        main.post(() -> {
            if (!show) {
                if (showing != null) EndCardOverlay.hide();
                showing = null;
                return;
            }
            if (showing == surface) return;
            Activity activity = NewXUtils.findUsableActivity(Utils.getContext());
            if (activity == null) return;
            EndCardPolicy.Plan plan = policy.planFor(surface);
            EndCardOverlay.show(activity, plan.showCheckmark, plan.animate);
            showing = surface;
        });
    }

    private static final class PrefsStore implements QuotaStore {
        private final SharedPreferences p;

        PrefsStore(SharedPreferences p) {
            this.p = p;
        }

        @Override public String date(Surface s) { return p.getString("date_" + s, null); }
        @Override public int count(Surface s) { return p.getInt("count_" + s, 0); }
        @Override public void set(Surface s, String isoDate, int count) { p.edit().putString("date_" + s, isoDate).putInt("count_" + s, count).apply(); }
        @Override public String animationDate() { return p.getString("animation_date", null); }
        @Override public void setAnimationDate(String isoDate) { p.edit().putString("animation_date", isoDate).apply(); }
    }
}
