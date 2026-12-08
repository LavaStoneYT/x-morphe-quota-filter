package app.morphe.extension.newx.pornfilter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import app.morphe.extension.newx.pornfilter.model.CloudflareDecisionClient;
import app.morphe.extension.newx.pornfilter.model.GeminiDecisionClient;
import app.morphe.extension.newx.pornfilter.model.HttpTransport;
import app.morphe.extension.newx.pornfilter.model.MockServer;
import app.morphe.extension.newx.pornfilter.model.ModelClient;
import app.morphe.extension.newx.pornfilter.model.ModelException;
import app.morphe.extension.newx.pornfilter.model.ModelRouter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.After;
import org.junit.Test;

public class PornFilterEngineTest {
    private interface Script {
        Map<String, Double> apply(Call c) throws ModelException;
    }

    private static final class Call {
        final String context;
        final List<ModelClient.Media> media;
        final List<ModelClient.Question> questions;

        Call(String context, List<ModelClient.Media> media, List<ModelClient.Question> questions) {
            this.context = context;
            this.media = media;
            this.questions = questions;
        }

        List<String> questionIds() {
            List<String> ids = new ArrayList<>();
            for (ModelClient.Question q : questions) ids.add(q.id);
            return ids;
        }
    }

    private static final class Fake implements ModelClient {
        final List<Call> calls = Collections.synchronizedList(new ArrayList<>());
        volatile Script script;

        Fake(Script s) {
            script = s;
        }

        @Override
        public Map<String, Double> ask(String context, List<Media> media, List<Question> questions) throws ModelException {
            Call c = new Call(context, media, questions);
            calls.add(c);
            return script.apply(c);
        }
    }

    private static Script always(double p) {
        return c -> {
            Map<String, Double> m = new HashMap<>();
            for (ModelClient.Question q : c.questions) m.put(q.id, p);
            return m;
        };
    }

    private static Script failing(ModelException.Kind k) {
        return c -> {
            throw new ModelException(k, "boom");
        };
    }

    private static final class FakeMedia implements MediaSource {
        final List<String> images = Collections.synchronizedList(new ArrayList<>());
        final Set<String> sections = Collections.synchronizedSet(new HashSet<>());

        @Override
        public ModelClient.Media image(String url) {
            images.add(url);
            return new ModelClient.Media("image/jpeg", new byte[] {1});
        }

        @Override
        public ModelClient.Media videoSection(MediaRef media, VideoRouting.Section section) {
            sections.add(media.mediaId + ":" + section.index);
            return new ModelClient.Media("video/mp4", new byte[] {2});
        }
    }

    private final ExecutorService pool = Executors.newFixedThreadPool(3);

    @After public void stop() {
        pool.shutdownNow();
    }

    private static final KeywordMatcher MATCHER = KeywordMatcher.build(
            Arrays.asList(new WordEntry(WordEntry.Tier.EXPLICIT, "en", "porn")), Collections.emptyList());

    private final AtomicLong clock = new AtomicLong(1_000_000);
    private final PYesStore.Memory store = new PYesStore.Memory();
    private final FakeMedia media = new FakeMedia();
    private Fake gemini = new Fake(always(0.01));
    private Fake clef = new Fake(always(0.01));
    private Fake omni = new Fake(always(0.01));

    private PornFilterEngine engine() {
        PornFilterEngine.Config cfg = new PornFilterEngine.Config();
        cfg.waitMs = 5000;
        cfg.backoffBaseMs = 1000;
        return new PornFilterEngine(() -> MATCHER, store, new ModelRouter(gemini, clef, omni), media, pool, clock::get, cfg);
    }

    private static PostSnapshot post(String canonical, String quotedCanonical) {
        return PostSnapshotParser.parse(Fixtures.item(canonical, quotedCanonical, null));
    }

    private static final ScanPlanner.PostLookup NO_LOOKUP = id -> null;

    @Test public void localHitHidesWithoutAnyModelCallAndIsNotCached() {
        PornFilterEngine e = engine();
        PornFilterEngine.Decision d = e.evaluate(post(Fixtures.canonical("1", "free porn videos", "null"), null), NO_LOOKUP, true);
        assertEquals(PornFilterEngine.Verdict.HIDE_LOCAL, d.verdict);
        assertEquals(1.0, d.maxScore, 0);
        assertEquals(0, gemini.calls.size() + clef.calls.size() + omni.calls.size());
        assertEquals(0, store.size());
    }

    @Test public void localHitInQuotedOrParentTextHidesToo() {
        PornFilterEngine e = engine();
        PostSnapshot quotes = post(Fixtures.canonical("1", "nice", "null"), Fixtures.canonical("2", "porn here", "null"));
        assertEquals(PornFilterEngine.Verdict.HIDE_LOCAL, e.evaluate(quotes, NO_LOOKUP, true).verdict);
        PostSnapshot parent = post(Fixtures.canonical("9", "porn parent", "null"), null);
        PostSnapshot reply = post(Fixtures.canonical("3", "lol", "9"), null);
        assertEquals(PornFilterEngine.Verdict.HIDE_LOCAL, e.evaluate(reply, id -> "9".equals(id) ? parent : null, true).verdict);
        assertEquals(0, gemini.calls.size());
    }

    @Test public void cleanTextIsShownThenServedFromTheCache() {
        PornFilterEngine e = engine();
        PostSnapshot p = post(Fixtures.canonical("1", "lovely weather", "null"), null);
        assertEquals(PornFilterEngine.Verdict.SHOW, e.evaluate(p, NO_LOOKUP, true).verdict);
        assertEquals(PornFilterEngine.Verdict.SHOW, e.evaluate(p, NO_LOOKUP, true).verdict);
        assertEquals(1, gemini.calls.size());
        assertEquals(0.01, store.get("t:1"), 1e-9);
    }

    @Test public void thresholdChangesNeedNoRescan() {
        gemini = new Fake(always(0.05));
        PornFilterEngine e = engine();
        PostSnapshot p = post(Fixtures.canonical("1", "hello", "null"), null);
        assertEquals(PornFilterEngine.Verdict.SHOW, e.evaluate(p, NO_LOOKUP, true).verdict);
        e.config.threshold = 0.01;
        assertEquals(PornFilterEngine.Verdict.HIDE_SCORE, e.evaluate(p, NO_LOOKUP, true).verdict);
        assertEquals("raw P(yes) is cached, so no rescan", 1, gemini.calls.size());
    }

    @Test public void aFlaggedQuotedPostHidesTheQuotingItem() {
        gemini = new Fake(c -> {
            Map<String, Double> m = new HashMap<>();
            m.put("std", c.context.equals("POST:\nquoted words") ? 0.9 : 0.01);
            return m;
        });
        PornFilterEngine e = engine();
        PostSnapshot p = post(Fixtures.canonical("1", "outer words", "null"), Fixtures.canonical("2", "quoted words", "null"));
        PornFilterEngine.Decision d = e.evaluate(p, NO_LOOKUP, true);
        assertEquals(PornFilterEngine.Verdict.HIDE_SCORE, d.verdict);
        assertTrue(d.maxScore >= 0.9);
        // the outer post's own request carried the quoted text as context
        boolean sawContext = false;
        for (Call c : gemini.calls) sawContext |= c.context.contains("QUOTED POST:\nquoted words");
        assertTrue(sawContext);
    }

    @Test public void aFlaggedParentPostHidesTheReply() {
        gemini = new Fake(c -> {
            Map<String, Double> m = new HashMap<>();
            m.put("std", c.context.equals("POST:\nparent words") ? 0.8 : 0.01);
            return m;
        });
        PornFilterEngine e = engine();
        PostSnapshot parent = post(Fixtures.canonical("9", "parent words", "null"), null);
        PostSnapshot reply = post(Fixtures.canonical("3", "a reply", "9"), null);
        assertEquals(PornFilterEngine.Verdict.HIDE_SCORE, e.evaluate(reply, id -> "9".equals(id) ? parent : null, true).verdict);
    }

    @Test public void failClosedWhenEveryModelFailsOrIsRejected() {
        for (ModelException.Kind kind : new ModelException.Kind[] {ModelException.Kind.RETRYABLE, ModelException.Kind.REJECTED}) {
            gemini = new Fake(failing(kind));
            clef = new Fake(failing(kind));
            PornFilterEngine e = engine();
            PornFilterEngine.Decision d = e.evaluate(post(Fixtures.canonical("1", "hello", "null"), null), NO_LOOKUP, true);
            assertFalse("must stay hidden on " + kind, d.visible());
        }
    }

    @Test public void uiThreadModeNeverBlocksAndStaysHiddenUntilTheAnswerIsCached() throws Exception {
        PornFilterEngine e = engine();
        PostSnapshot p = post(Fixtures.canonical("1", "hello", "null"), null);
        assertEquals(PornFilterEngine.Verdict.HIDE_PENDING, e.evaluate(p, NO_LOOKUP, false).verdict);
        long end = System.currentTimeMillis() + 3000;
        while (store.get("t:1") == null && System.currentTimeMillis() < end) Thread.sleep(10);
        assertNotNull("the scan runs in the background", store.get("t:1"));
        assertEquals(PornFilterEngine.Verdict.SHOW, e.evaluate(p, NO_LOOKUP, false).verdict);
    }

    @Test public void failedScansRetryWithBackoffThenSucceed() {
        gemini = new Fake(failing(ModelException.Kind.RETRYABLE));
        clef = new Fake(failing(ModelException.Kind.RETRYABLE));
        PornFilterEngine e = engine();
        PostSnapshot p = post(Fixtures.canonical("1", "hello", "null"), null);
        assertFalse(e.evaluate(p, NO_LOOKUP, true).visible());
        assertEquals(1, gemini.calls.size());
        PornFilterEngine.Decision again = e.evaluate(p, NO_LOOKUP, true);
        assertEquals("still backing off: no new request", 1, gemini.calls.size());
        assertEquals(PornFilterEngine.Verdict.HIDE_FAILED, again.verdict);
        gemini.script = always(0.01);
        clock.addAndGet(1500);
        assertEquals(PornFilterEngine.Verdict.SHOW, e.evaluate(p, NO_LOOKUP, true).verdict);
        assertEquals(2, gemini.calls.size());
    }

    @Test public void geminiFailureFallsBackToClef() {
        gemini = new Fake(failing(ModelException.Kind.RETRYABLE));
        PornFilterEngine e = engine();
        assertEquals(PornFilterEngine.Verdict.SHOW, e.evaluate(post(Fixtures.canonical("1", "hello", "null"), null), NO_LOOKUP, true).verdict);
        assertEquals(1, gemini.calls.size());
        assertEquals(1, clef.calls.size());
    }

    @Test public void providerSafetyBlockCountsAsOneAndSkipsFallback() {
        gemini = new Fake(failing(ModelException.Kind.SAFETY_BLOCK));
        PornFilterEngine e = engine();
        PornFilterEngine.Decision d = e.evaluate(post(Fixtures.canonical("1", "hello", "null"), null), NO_LOOKUP, true);
        assertEquals(PornFilterEngine.Verdict.HIDE_SCORE, d.verdict);
        assertEquals(1.0, d.maxScore, 0);
        assertEquals(0, clef.calls.size());
    }

    private PostSnapshot videoPost(long durationMs) {
        return post(Fixtures.canonical("1", "", "null", Fixtures.video("55", durationMs)), null);
    }

    @Test public void videosUpTo60sUseOneRequest() {
        assertEquals(PornFilterEngine.Verdict.SHOW, engine().evaluate(videoPost(45_000), NO_LOOKUP, true).verdict);
        assertEquals(1, omni.calls.size());
        assertEquals(Arrays.asList("std"), omni.calls.get(0).questionIds());
        assertEquals(Collections.singleton("55:0"), media.sections);
    }

    @Test public void a90sVideoSendsTwoSectionRequestsWithTheStandardQuestionOnly() {
        assertEquals(PornFilterEngine.Verdict.SHOW, engine().evaluate(videoPost(90_000), NO_LOOKUP, true).verdict);
        assertEquals(2, omni.calls.size());
        for (Call c : omni.calls) assertEquals(Arrays.asList("std"), c.questionIds());
        assertEquals(new HashSet<>(Arrays.asList("55:0", "55:1")), media.sections);
    }

    @Test public void a120sVideoAlsoAsksTheStartOfVideoQuestionOnBothSections() {
        omni = new Fake(c -> {
            Map<String, Double> m = new HashMap<>();
            m.put("std", 0.01);
            if (c.questionIds().contains("start")) m.put("start", 0.8);
            return m;
        });
        PornFilterEngine.Decision d = engine().evaluate(videoPost(120_000), NO_LOOKUP, true);
        assertEquals(2, omni.calls.size());
        for (Call c : omni.calls) assertEquals(Arrays.asList("std", "start"), c.questionIds());
        assertEquals("a high start-of-video answer hides the post even when the standard answer is low", PornFilterEngine.Verdict.HIDE_SCORE, d.verdict);
        assertEquals(0.8, store.get("v:55:s0:start"), 1e-9);
        assertEquals(0.01, store.get("v:55:s1:std"), 1e-9);
    }

    @Test public void anySectionCanHideAndTheOtherSectionIsStillCached() {
        omni = new Fake(c -> {
            Map<String, Double> m = new HashMap<>();
            for (ModelClient.Question q : c.questions) m.put(q.id, 0.01);
            return m;
        });
        PornFilterEngine e = engine();
        e.evaluate(videoPost(90_000), NO_LOOKUP, true);
        store.put("v:55:s1:std", 0.7);
        assertEquals(PornFilterEngine.Verdict.HIDE_SCORE, e.evaluate(videoPost(90_000), NO_LOOKUP, true).verdict);
    }

    @Test public void videosOver120sAreOneTrimmedRequest() {
        assertEquals(PornFilterEngine.Verdict.SHOW, engine().evaluate(videoPost(300_000), NO_LOOKUP, true).verdict);
        assertEquals(1, omni.calls.size());
        assertEquals(Arrays.asList("std"), omni.calls.get(0).questionIds());
    }

    @Test public void imagesAreFetchedAndScanned() {
        PostSnapshot p = post(Fixtures.canonical("1", "", "null", Fixtures.image("11", "https://pbs.twimg.com/media/a.jpg")), null);
        assertEquals(PornFilterEngine.Verdict.SHOW, engine().evaluate(p, NO_LOOKUP, true).verdict);
        assertEquals(Arrays.asList("https://pbs.twimg.com/media/a.jpg"), media.images);
        assertEquals(1, gemini.calls.get(0).media.size());
    }

    @Test public void revealOverridesButTheFilterRemembersItHidIt() {
        PornFilterEngine e = engine();
        PostSnapshot p = post(Fixtures.canonical("1", "porn", "null"), null);
        assertFalse(e.evaluate(p, NO_LOOKUP, true).visible());
        assertFalse(e.isRevealed("1"));
        e.reveal("1");
        assertEquals(PornFilterEngine.Verdict.SHOW_REVEALED, e.evaluate(p, NO_LOOKUP, true).verdict);
        assertTrue("filter-hidden posts never count toward a quota, even after View anyway", e.wasHiddenByFilter("1"));
    }

    @Test public void aPostThatWasOnlyPendingAndThenCameBackCleanIsNotConsideredHiddenByTheFilter() throws Exception {
        PornFilterEngine e = engine();
        PostSnapshot p = post(Fixtures.canonical("1", "hello", "null"), null);
        assertEquals(PornFilterEngine.Verdict.HIDE_PENDING, e.evaluate(p, NO_LOOKUP, false).verdict);
        e.awaitPending(3000);
        assertEquals(PornFilterEngine.Verdict.SHOW, e.evaluate(p, NO_LOOKUP, false).verdict);
        assertFalse("it never showed a flag, so it still counts toward quotas", e.wasHiddenByFilter("1"));
    }

    @Test public void aFlaggedPostIsRememberedAsHiddenByTheFilter() {
        PornFilterEngine e = engine();
        e.evaluate(post(Fixtures.canonical("1", "porn", "null"), null), NO_LOOKUP, true);
        assertTrue(e.wasHiddenByFilter("1"));
        assertTrue(e.hiddenIds().contains("1"));
    }

    @Test public void aPostThatAlsoAppearsOnItsOwnIsScannedOnce() {
        PornFilterEngine e = engine();
        String shared = Fixtures.canonical("200", "shared", "null");
        e.evaluate(post(Fixtures.canonical("100", "outer", "null"), shared), NO_LOOKUP, true);
        int before = 0;
        for (Call c : gemini.calls) if (c.context.equals("POST:\nshared")) before++;
        e.evaluate(PostSnapshotParser.parse(Fixtures.item(shared, null, null)), NO_LOOKUP, true);
        int after = 0;
        for (Call c : gemini.calls) if (c.context.equals("POST:\nshared")) after++;
        assertEquals(1, before);
        assertEquals("the standalone appearance reuses the cached answer", 1, after);
    }

    @Test public void sectionRequestsReachTheWireAsSpecified() throws Exception {
        HttpTransport http = new HttpTransport.Default();
        try (MockServer mock = new MockServer()) {
            mock.handler = r -> {
                StringBuilder ans = new StringBuilder("{\"result\":{\"answers\":{");
                boolean first = true;
                for (String id : new String[] {"std", "start"}) {
                    if (r.body.contains("\"" + id + "\":{\"type\":\"noul\"")) {
                        if (!first) ans.append(',');
                        ans.append('"').append(id).append("\":{\"type\":\"noul\",\"noul\":0.02}");
                        first = false;
                    }
                }
                return new Object[] {200, ans.append("}},\"success\":true}").toString()};
            };
            ModelRouter router = new ModelRouter(
                    new GeminiDecisionClient(mock.base(), () -> "k", http, 3000),
                    new CloudflareDecisionClient(mock.base(), "clef", () -> "t", () -> "a", http, 3000),
                    new CloudflareDecisionClient(mock.base(), "clef-omni", () -> "t", () -> "a", http, 3000));
            PornFilterEngine.Config cfg = new PornFilterEngine.Config();
            PornFilterEngine e = new PornFilterEngine(() -> MATCHER, new PYesStore.Memory(), router, media, pool, clock::get, cfg);

            assertEquals(PornFilterEngine.Verdict.SHOW, e.evaluate(videoPost(90_000), NO_LOOKUP, true).verdict);
            assertEquals("~90 s: two section requests", 2, mock.log.size());
            for (MockServer.Recorded r : mock.log) {
                assertTrue(r.path.endsWith("/clef-omni"));
                assertTrue(r.body.contains("\"videos\":[\"data:video/mp4;base64,"));
                assertTrue(r.body.contains("\"std\":"));
                assertFalse("no start-of-video question under 120 s", r.body.contains("\"start\":"));
            }
            mock.log.clear();
            PostSnapshot p120 = PostSnapshotParser.parse(Fixtures.item(Fixtures.canonical("2", "", "null", Fixtures.video("66", 120_000)), null, null));
            assertEquals(PornFilterEngine.Verdict.SHOW, e.evaluate(p120, NO_LOOKUP, true).verdict);
            assertEquals("120 s: two section requests", 2, mock.log.size());
            for (MockServer.Recorded r : mock.log) {
                assertTrue(r.body.contains("\"std\":") && r.body.contains("\"start\":"));
                assertTrue(r.body.contains(ModelClient.START_QUESTION));
            }
        }
    }
}
