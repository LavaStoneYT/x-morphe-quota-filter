package app.morphe.extension.newx.pornfilter;

import app.morphe.extension.newx.pornfilter.model.ModelClient;
import app.morphe.extension.newx.pornfilter.model.ModelException;
import app.morphe.extension.newx.pornfilter.model.ModelRouter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Decides whether a timeline item may be shown. Order: the offline keyword list first (a hit counts as P(yes)=1.0,
 * is recomputed locally and never cached, and skips every model call), then cached raw P(yes) values, then bounded
 * concurrent model scans. Fail closed: an item is shown only when EVERY required component has a cached answer
 * below the threshold. A miss never reveals anything; unscanned or failed components keep the item hidden.
 */
public final class PornFilterEngine {
    public enum Verdict { SHOW, SHOW_REVEALED, HIDE_LOCAL, HIDE_SCORE, HIDE_PENDING, HIDE_FAILED }

    public static final class Decision {
        public final Verdict verdict;
        public final double maxScore;

        Decision(Verdict verdict, double maxScore) {
            this.verdict = verdict;
            this.maxScore = maxScore;
        }

        public boolean visible() {
            return verdict == Verdict.SHOW || verdict == Verdict.SHOW_REVEALED;
        }
    }

    public static final class Config {
        public volatile double threshold = 0.10;
        public long waitMs = 8_000;
        public long backoffBaseMs = 2_000;
        public long backoffMaxMs = 60_000;
    }

    private static final class Failure {
        int count;
        long retryAtMs;
    }

    private final Supplier<KeywordMatcher> matcher;
    private final PYesStore store;
    private final ModelRouter router;
    private final MediaSource media;
    private final ExecutorService executor;
    private final LongSupplier clockMs;
    public final Config config;

    private final ConcurrentHashMap<String, Future<?>> inFlight = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Failure> failures = new ConcurrentHashMap<>();
    private final Set<String> revealed = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Set<String> hiddenByFilter = Collections.newSetFromMap(new ConcurrentHashMap<>());

    public PornFilterEngine(Supplier<KeywordMatcher> matcher, PYesStore store, ModelRouter router, MediaSource media,
                            ExecutorService executor, LongSupplier clockMs, Config config) {
        this.matcher = matcher;
        this.store = store;
        this.router = router;
        this.media = media;
        this.executor = executor;
        this.clockMs = clockMs;
        this.config = config;
    }

    /** "View anyway": show this post from now on. */
    public void reveal(String postId) {
        revealed.add(postId);
        hiddenByFilter.add(postId); // only a hidden post can be revealed; it never counts toward a quota afterwards
    }

    public boolean isRevealed(String postId) {
        return revealed.contains(postId);
    }

    /** True when the filter has hidden this post at any point (revealed or not): such posts never count toward a quota. */
    public boolean wasHiddenByFilter(String postId) {
        return hiddenByFilter.contains(postId);
    }

    /**
     * @param mayBlock when true, waits up to {@link Config#waitMs} for scans started by this call; when false
     *                 (UI thread) it only starts scans and answers from what is cached.
     */
    public Decision evaluate(PostSnapshot item, ScanPlanner.PostLookup lookup, boolean mayBlock) {
        ScanPlan plan = ScanPlanner.plan(item, lookup);
        Decision d = decide(plan, item, mayBlock);
        // Only posts the filter actually flagged are remembered. A post that was merely waiting for its scan and then
        // came back clean was never hidden by the filter, so it must still count toward a quota when displayed.
        if (item != null && item.id != null && (d.verdict == Verdict.HIDE_LOCAL || d.verdict == Verdict.HIDE_SCORE)) {
            hiddenByFilter.add(item.id);
        }
        return d;
    }

    private Decision decide(ScanPlan plan, PostSnapshot item, boolean mayBlock) {
        if (item != null && item.id != null && revealed.contains(item.id)) return new Decision(Verdict.SHOW_REVEALED, 0);
        for (String text : plan.localTexts) {
            if (matcher.get().match(text).isHit()) return new Decision(Verdict.HIDE_LOCAL, 1.0);
        }
        List<Future<?>> started = new ArrayList<>();
        schedule(plan, started);
        if (mayBlock && !started.isEmpty()) {
            long deadline = clockMs.getAsLong() + config.waitMs;
            for (Future<?> f : started) {
                long left = deadline - clockMs.getAsLong();
                if (left <= 0) break;
                try {
                    f.get(left, TimeUnit.MILLISECONDS);
                } catch (Exception ignored) {
                    // timeout or task failure: the item simply stays hidden until the answer arrives
                }
            }
        }
        double max = 0;
        boolean missing = false;
        for (String key : plan.requiredKeys()) {
            Double p = store.get(key);
            if (p == null) missing = true;
            else max = Math.max(max, p);
        }
        if (max >= config.threshold) return new Decision(Verdict.HIDE_SCORE, max);
        if (missing) {
            boolean failed = false;
            for (String k : taskKeys(plan)) {
                Failure f = failures.get(k);
                failed |= f != null && f.count > 0;
            }
            return new Decision(failed && started.isEmpty() ? Verdict.HIDE_FAILED : Verdict.HIDE_PENDING, max);
        }
        return new Decision(Verdict.SHOW, max);
    }

    private static List<String> taskKeys(ScanPlan plan) {
        List<String> keys = new ArrayList<>();
        for (ScanPlan.TextTask t : plan.textTasks) keys.add(t.cacheKey);
        for (ScanPlan.ImageTask t : plan.imageTasks) keys.add(t.cacheKey);
        for (ScanPlan.VideoTask t : plan.videoTasks) keys.add(t.cacheKey(CacheKeys.Q_STANDARD));
        return keys;
    }

    private void schedule(ScanPlan plan, List<Future<?>> started) {
        for (ScanPlan.TextTask t : plan.textTasks) {
            if (store.get(t.cacheKey) == null) submit(t.cacheKey, started, () -> runText(t));
        }
        for (ScanPlan.ImageTask t : plan.imageTasks) {
            if (store.get(t.cacheKey) == null) submit(t.cacheKey, started, () -> runImage(t));
        }
        for (ScanPlan.VideoTask t : plan.videoTasks) {
            boolean missing = false;
            for (String q : t.questionIds()) missing |= store.get(t.cacheKey(q)) == null;
            if (missing) submit(t.cacheKey(CacheKeys.Q_STANDARD), started, () -> runVideo(t));
        }
    }

    private void submit(String taskKey, List<Future<?>> started, Runnable job) {
        Failure f = failures.get(taskKey);
        if (f != null && clockMs.getAsLong() < f.retryAtMs) return; // still backing off
        Future<?> existing = inFlight.get(taskKey);
        if (existing != null && !existing.isDone()) {
            started.add(existing);
            return;
        }
        Future<?> fut = executor.submit(() -> {
            try {
                job.run();
                failures.remove(taskKey);
            } catch (RuntimeException e) {
                recordFailure(taskKey);
            } finally {
                inFlight.remove(taskKey);
            }
        });
        inFlight.put(taskKey, fut);
        started.add(fut);
    }

    private void recordFailure(String taskKey) {
        Failure f = failures.computeIfAbsent(taskKey, k -> new Failure());
        f.count++;
        long delay = Math.min(config.backoffMaxMs, config.backoffBaseMs * (1L << Math.min(f.count - 1, 16)));
        f.retryAtMs = clockMs.getAsLong() + delay;
    }

    /** Wraps checked failures so {@link #submit} can apply backoff; a safety block is stored as P(yes)=1.0. */
    private static final class ScanFailure extends RuntimeException {
        ScanFailure(Throwable cause) {
            super(cause);
        }
    }

    private void runText(ScanPlan.TextTask t) {
        List<ModelClient.Question> q = Collections.singletonList(new ModelClient.Question(CacheKeys.Q_STANDARD, ModelClient.STANDARD_QUESTION));
        try {
            store.put(t.cacheKey, router.askTextOrImage(t.context, Collections.emptyList(), q).get(CacheKeys.Q_STANDARD));
        } catch (ModelException e) {
            handle(e, Collections.singletonList(t.cacheKey));
        }
    }

    private void runImage(ScanPlan.ImageTask t) {
        List<ModelClient.Question> q = Collections.singletonList(new ModelClient.Question(CacheKeys.Q_STANDARD, ModelClient.STANDARD_QUESTION));
        try {
            ModelClient.Media image = media.image(t.url);
            store.put(t.cacheKey, router.askTextOrImage(t.context, Collections.singletonList(image), q).get(CacheKeys.Q_STANDARD));
        } catch (IOException e) {
            throw new ScanFailure(e);
        } catch (ModelException e) {
            handle(e, Collections.singletonList(t.cacheKey));
        }
    }

    private void runVideo(ScanPlan.VideoTask t) {
        List<ModelClient.Question> qs = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        for (String qid : t.questionIds()) {
            qs.add(new ModelClient.Question(qid, CacheKeys.Q_START.equals(qid) ? ModelClient.START_QUESTION : ModelClient.STANDARD_QUESTION));
            keys.add(t.cacheKey(qid));
        }
        try {
            ModelClient.Media clip = media.videoSection(t.media, t.section);
            Map<String, Double> answers = router.askVideo(t.context, clip, qs);
            for (String qid : t.questionIds()) store.put(t.cacheKey(qid), answers.get(qid));
        } catch (IOException e) {
            throw new ScanFailure(e);
        } catch (ModelException e) {
            handle(e, keys);
        }
    }

    private void handle(ModelException e, List<String> keys) {
        if (e.kind == ModelException.Kind.SAFETY_BLOCK) {
            for (String k : keys) store.put(k, 1.0); // the provider refused the content itself: treat as P(yes)=1.0
            return;
        }
        throw new ScanFailure(e);
    }

    /** Waits (bounded) for every scan currently in flight; lets a caller start scans for a whole batch, then wait once. */
    public void awaitPending(long timeoutMs) {
        long deadline = clockMs.getAsLong() + timeoutMs;
        for (Future<?> f : new ArrayList<>(inFlight.values())) {
            long left = deadline - clockMs.getAsLong();
            if (left <= 0) return;
            try {
                f.get(left, TimeUnit.MILLISECONDS);
            } catch (Exception ignored) {
                // still running or failed: the affected items stay hidden
            }
        }
    }

    /** Distinct post ids hidden by the filter so far (diagnostics and quota exclusion). */
    public Set<String> hiddenIds() {
        return new HashSet<>(hiddenByFilter);
    }
}
