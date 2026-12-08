package app.morphe.extension.newx.timeline;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import app.morphe.extension.newx.pornfilter.KeywordMatcher;
import app.morphe.extension.newx.pornfilter.MediaSource;
import app.morphe.extension.newx.pornfilter.PYesStore;
import app.morphe.extension.newx.pornfilter.PornFilterEngine;
import app.morphe.extension.newx.pornfilter.WordEntry;
import app.morphe.extension.newx.pornfilter.model.ModelClient;
import app.morphe.extension.newx.pornfilter.model.ModelException;
import app.morphe.extension.newx.pornfilter.model.ModelRouter;
import app.morphe.extension.newx.quota.DailyQuota;
import app.morphe.extension.newx.quota.QuotaStore;
import app.morphe.extension.newx.quota.QuotaWindow;
import app.morphe.extension.newx.quota.Surface;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.After;
import org.junit.Test;

public class PipelineStageTest {
    // ---- fake timeline model -------------------------------------------------------------------------------
    static final class Post {
        final String id;
        final String text;

        Post(String id, String text) {
            this.id = id;
            this.text = text;
        }

        @Override public String toString() {
            return "UrtTimelinePost(postResult=ContextualPost(canonicalPost=CanonicalPost(id=" + id + ", text=" + text
                    + ", timestamp=1, media=[], entityList=[], author=null, legacyCard=null, selfThreadId=null, repliedPostId=null,"
                    + " inlineActionEntry=null), quotedPost=null, rePostedPost=null), sortIndex=1, entryId=tweet-" + id + ")";
        }
    }

    static final class Module {
        final String entryId;
        final List<Object> children;

        Module(String entryId, Object... children) {
            this.entryId = entryId;
            this.children = new ArrayList<>(Arrays.asList(children));
        }
    }

    static final class Wrapper {
        final Object item;

        Wrapper(Object item) {
            this.item = item;
        }
    }

    static final class Other {
        final String name;

        Other(String name) {
            this.name = name;
        }

        @Override public String toString() {
            return name;
        }
    }

    private static final TimelineModelAccess ACCESS = new TimelineModelAccess() {
        @Override boolean isPost(Object v) { return v instanceof Post; }
        @Override boolean isModule(Object v) { return v instanceof Module; }
        @Override boolean isModuleItem(Object v) { return v instanceof Wrapper; }
        @Override Object getModuleItem(Object w) { return ((Wrapper) w).item; }
        @Override List<?> getModuleChildren(Object m) { return ((Module) m).children; }
        @Override String getModuleEntryId(Object m) { return ((Module) m).entryId; }
        @Override Object getPostId(Object p) { return ((Post) p).id; }
        @Override String getPostText(Object p) { return ((Post) p).text; }
    };

    private static final PipelineStage.ListOps OPS = new PipelineStage.ListOps() {
        @Override public Object rebuild(List<Object> items) { return items; }
        @Override public boolean isWhoToFollow(String entryId) { return entryId != null && entryId.startsWith("who-to-follow"); }
    };

    // ---- fake services ---------------------------------------------------------------------------------------
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final QuotaStore.Memory quotaStore = new QuotaStore.Memory();
    private final DailyQuota daily = new DailyQuota(quotaStore, () -> "2026-12-04");
    private final QuotaWindow window = new QuotaWindow(daily, 5);
    private final Map<Surface, Integer> quotas = new HashMap<>();
    private final List<String> endCardLog = new ArrayList<>();

    @After public void stop() {
        pool.shutdownNow();
    }

    private PornFilterEngine engine(boolean modelsFail) {
        KeywordMatcher m = KeywordMatcher.build(Arrays.asList(new WordEntry(WordEntry.Tier.EXPLICIT, "en", "porn")), Collections.emptyList());
        ModelClient ok = (ctx, media, qs) -> {
            Map<String, Double> a = new HashMap<>();
            for (ModelClient.Question q : qs) a.put(q.id, 0.01);
            return a;
        };
        ModelClient failing = (ctx, media, qs) -> {
            throw new ModelException(ModelException.Kind.RETRYABLE, "down");
        };
        ModelClient c = modelsFail ? failing : ok;
        MediaSource noMedia = new MediaSource() {
            @Override public ModelClient.Media image(String url) { return new ModelClient.Media("image/jpeg", new byte[1]); }
            @Override public ModelClient.Media videoSection(app.morphe.extension.newx.pornfilter.MediaRef r, app.morphe.extension.newx.pornfilter.VideoRouting.Section s) { return new ModelClient.Media("video/mp4", new byte[1]); }
        };
        return new PornFilterEngine(() -> m, new PYesStore.Memory(), new ModelRouter(c, c, c), noMedia, pool, System::currentTimeMillis, new PornFilterEngine.Config());
    }

    private PipelineStage.Host host(PornFilterEngine engine, boolean quota) {
        return new PipelineStage.Host() {
            @Override public PornFilterEngine filterEngine() { return engine; }
            @Override public QuotaWindow quotaWindow() { return quota ? window : null; }
            @Override public int quotaFor(Surface s) { return quotas.getOrDefault(s, 0); }
            @Override public boolean mayBlock() { return true; }
            @Override public long scanWaitMs() { return 3000; }
            @Override public void endCard(Surface s, boolean show) { endCardLog.add(s + ":" + show); }
        };
    }

    private static List<Object> list(Object... items) {
        return new ArrayList<>(Arrays.asList(items));
    }

    private List<Object> run(List<Object> items, String type, PipelineStage.Host host) {
        return PipelineStage.run(items, ACCESS, host, OPS, type);
    }

    // ---- tests ---------------------------------------------------------------------------------------------
    @Test public void withNoFeatureEnabledTheListIsLeftAlone() {
        assertNull(run(list(new Post("1", "hi")), "FOR_YOU", host(null, false)));
    }

    @Test public void filterRemovesFlaggedPostsAndWholeConversationsContainingOne() {
        Post clean = new Post("1", "hello");
        Object trend = new Other("trend");
        List<Object> in = list(clean, new Post("2", "free porn"),
                new Module("conversation-9", new Wrapper(new Post("3", "fine")), new Wrapper(new Post("4", "porn reply"))), trend);
        List<Object> out = run(in, "CONVERSATION", host(engine(false), false));
        assertEquals(Arrays.asList(clean, trend), out);
    }

    @Test public void aConversationWithOnlyCleanPostsStays() {
        Module m = new Module("conversation-9", new Wrapper(new Post("3", "fine")), new Wrapper(new Post("4", "also fine")));
        assertNull("nothing to change", run(list(m), "FOR_YOU", host(engine(false), false)));
    }

    @Test public void quotaKeepsOnlyTheAllowedPostsInOrder() {
        quotas.put(Surface.HOME, 2);
        Post p1 = new Post("1", "a"), p2 = new Post("2", "b");
        List<Object> out = run(list(p1, p2, new Post("3", "c"), new Post("4", "d")), "FOR_YOU", host(null, true));
        assertEquals(Arrays.asList(p1, p2), out);
        assertEquals(Arrays.asList("HOME:false"), endCardLog);
        assertEquals(2, daily.count(Surface.HOME));
    }

    @Test public void whoToFollowStaysInPlaceUntilTheQuotaIsReachedThenMovesToTheEnd() {
        quotas.put(Surface.HOME, 3);
        Post p1 = new Post("1", "a"), p2 = new Post("2", "b"), p3 = new Post("3", "c");
        Module wtf = new Module("who-to-follow-1");
        // step=5 admits 3 (the whole quota) at once, so the quota is reached on the first pass
        List<Object> out = run(list(p1, wtf, p2, p3, new Post("4", "d")), "FOR_YOU", host(null, true));
        assertEquals(Arrays.asList(p1, p2, p3, wtf), out);
    }

    @Test public void whoToFollowIsKeptInPlaceWhileQuotaRemains() {
        quotas.put(Surface.HOME, 50);
        Post p1 = new Post("1", "a"), p2 = new Post("2", "b");
        Module wtf = new Module("who-to-follow-1");
        List<Object> out = run(list(p1, wtf, p2), "FOR_YOU", host(null, true));
        assertNull("everything allowed and in place", out);
    }

    @Test public void searchEndsWithNoSuggestionsModule() {
        quotas.put(Surface.SEARCH, 1);
        Post p1 = new Post("1", "a");
        List<Object> out = run(list(p1, new Module("who-to-follow-1"), new Post("2", "b")), "SEARCH_TOP", host(null, true));
        assertEquals(Arrays.asList(p1), out);
    }

    @Test public void endCardIsRequestedOnlyAfterTheAppPagesBeyondTheLastAllowedPost() {
        quotas.put(Surface.HOME, 2);
        PipelineStage.Host h = host(null, true);
        run(list(new Post("1", "a"), new Post("2", "b"), new Post("3", "c")), "FOR_YOU", h);
        run(list(new Post("1", "a"), new Post("2", "b"), new Post("3", "c")), "FOR_YOU", h);
        run(list(new Post("1", "a"), new Post("2", "b"), new Post("3", "c"), new Post("4", "d")), "FOR_YOU", h);
        assertEquals(Arrays.asList("HOME:false", "HOME:false", "HOME:true"), endCardLog);
    }

    @Test public void filterHiddenPostsNeverCountTowardsTheQuota() {
        quotas.put(Surface.HOME, 2);
        Post p1 = new Post("1", "a"), p2 = new Post("2", "b");
        List<Object> out = run(list(new Post("9", "porn"), p1, p2, new Post("3", "c")), "FOR_YOU", host(engine(false), true));
        assertEquals(Arrays.asList(p1, p2), out);
        assertEquals(2, daily.count(Surface.HOME));
    }

    @Test public void aRevealedPostIsShownButStillNotCounted() {
        quotas.put(Surface.HOME, 1);
        PornFilterEngine e = engine(false);
        Post bad = new Post("9", "porn"), p1 = new Post("1", "a"), p2 = new Post("2", "b");
        PipelineStage.Host h = host(e, true);
        run(list(bad, p1, p2), "FOR_YOU", h);          // hidden by the filter
        e.reveal("9");
        List<Object> out = run(list(bad, p1, p2), "FOR_YOU", h);
        assertTrue(out == null || out.contains(bad));
        assertEquals("only p1 was counted", 1, daily.count(Surface.HOME));
    }

    @Test public void timelinesTheQuotaDoesNotCoverStillGetFiltered() {
        quotas.put(Surface.HOME, 1);
        Post p1 = new Post("1", "a"), p2 = new Post("2", "b");
        List<Object> out = run(list(p1, new Post("3", "porn"), p2), "CONVERSATION", host(engine(false), true));
        assertEquals(Arrays.asList(p1, p2), out);
        assertEquals(0, daily.count(Surface.HOME));
    }

    @Test public void zeroQuotaIsOff() {
        quotas.put(Surface.HOME, 0);
        assertNull(run(list(new Post("1", "a"), new Post("2", "b")), "FOR_YOU", host(null, true)));
    }

    @Test public void conversationModuleCountsAsOneUnit() {
        quotas.put(Surface.HOME, 1);
        Module thread = new Module("conversation-1", new Wrapper(new Post("1", "a")), new Wrapper(new Post("2", "b")), new Wrapper(new Post("3", "c")));
        Post later = new Post("9", "z");
        List<Object> out = run(list(thread, later), "FOR_YOU", host(null, true));
        assertEquals(Arrays.asList(thread), out);
        assertEquals(1, daily.count(Surface.HOME));
    }

    @Test public void whenModelsAreDownPostsStayHiddenFailClosed() {
        Post p = new Post("1", "hello");
        List<Object> out = run(list(p), "FOR_YOU", host(engine(true), false));
        assertTrue(out != null && out.isEmpty());
    }

    @Test public void unchangedListReturnsNullSoTheOriginalIsKept() {
        Post p = new Post("1", "hello");
        PipelineStage.Host h = host(engine(false), false);
        assertEquals(Arrays.asList(p), run(list(p), "FOR_YOU", h) == null ? Arrays.asList(p) : null);
        assertSame(null, run(list(p), "FOR_YOU", h));
    }
}
