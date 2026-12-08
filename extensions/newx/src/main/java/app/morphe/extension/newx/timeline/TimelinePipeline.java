package app.morphe.extension.newx.timeline;

import android.os.Looper;
import android.util.Log;
import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.pornfilter.PornFilterEngine;
import app.morphe.extension.newx.pornfilter.android.FilterRuntime;
import app.morphe.extension.newx.quota.QuotaWindow;
import app.morphe.extension.newx.quota.Surface;
import app.morphe.extension.newx.quota.android.QuotaRuntime;
import java.util.ArrayList;
import java.util.List;

/**
 * Production entry for the daily-quota and porn-trigger-filter patches. Runs after the built-in timeline filters.
 * Each feature is active only when its patch was applied (its settings screen id is registered). Never logs post content.
 */
final class TimelinePipeline {
    private static final String TAG = "PikoQuotaFilter";
    static final String QUOTA_KEY = "newx.content.daily_quota";
    static final String FILTER_KEY = "newx.content.porn_filter";

    private static final PipelineStage.ListOps OPS = new PipelineStage.ListOps() {
        @Override
        public Object rebuild(List<Object> items) {
            return NewXTimelineFilter.rebuildImmutable(items);
        }

        @Override
        public boolean isWhoToFollow(String entryId) {
            return NewXTimelineFilter.whoToFollowEntryId(entryId);
        }
    };

    private TimelinePipeline() {}

    static Object process(Object items) {
        if (items == null) return null;
        boolean quotaOn = SettingsRegistry.isRegistered(QUOTA_KEY);
        boolean filterOn = SettingsRegistry.isRegistered(FILTER_KEY);
        if (!quotaOn && !filterOn) return items;
        if (!(items instanceof Iterable<?> iterable)) return items;
        List<Object> top = new ArrayList<>();
        for (Object o : iterable) top.add(o);
        TimelineModelAccess access = NewXTimelineFilter.modelAccess();
        try {
            List<Object> out = PipelineStage.run(top, access, new RuntimeHost(filterOn, quotaOn), OPS, TimelineContext.current());
            return out == null ? items : OPS.rebuild(out);
        } catch (RuntimeException e) {
            Log.w(TAG, "pipeline failed: " + e.getClass().getSimpleName());
            if (!filterOn) return items;
            // Fail closed: when the filter itself cannot run, no post (or conversation) is shown.
            List<Object> safe = new ArrayList<>();
            for (Object o : top) if (!access.isPost(o) && !access.isModule(o)) safe.add(o);
            return OPS.rebuild(safe);
        }
    }

    private static final class RuntimeHost implements PipelineStage.Host {
        private final boolean filterOn;
        private final boolean quotaOn;

        RuntimeHost(boolean filterOn, boolean quotaOn) {
            this.filterOn = filterOn;
            this.quotaOn = quotaOn;
        }

        @Override public PornFilterEngine filterEngine() { return filterOn ? FilterRuntime.get().engine() : null; }
        @Override public QuotaWindow quotaWindow() { return quotaOn ? QuotaRuntime.get().window() : null; }
        @Override public int quotaFor(Surface s) { return QuotaRuntime.get().quotaFor(s); }
        @Override public boolean mayBlock() { return Looper.myLooper() != Looper.getMainLooper(); }
        @Override public long scanWaitMs() { return 8_000; }
        @Override public void endCard(Surface s, boolean show) { QuotaRuntime.get().endCard(s, show); }
        @Override public void flagged(String postId, String snippet) { FilterRuntime.get().noteHidden(postId, snippet); }
    }
}
