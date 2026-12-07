package app.morphe.extension.newx.quota;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class QuotaTest {
    private String today = "2026-12-04";
    private final QuotaStore.Memory store = new QuotaStore.Memory();

    private DailyQuota daily() {
        return new DailyQuota(store, () -> today);
    }

    private static List<String> ids(int from, int to) {
        List<String> l = new ArrayList<>();
        for (int i = from; i <= to; i++) l.add("p" + i);
        return l;
    }

    @Test public void homeSharesOneCounterAcrossForYouAndFollowingAndSearchHasItsOwn() {
        assertEquals(Surface.HOME, Surface.of("FOR_YOU"));
        assertEquals(Surface.HOME, Surface.of("FOLLOWING"));
        assertEquals(Surface.SEARCH, Surface.of("SEARCH_TOP"));
        assertEquals(Surface.SEARCH, Surface.of("SEARCH_LATEST"));
        assertNull(Surface.of("CONVERSATION"));
        assertNull(Surface.of("BOOKMARKS"));
        assertNull(Surface.of(null));
        DailyQuota d = daily();
        d.record(Surface.HOME, "a");
        d.record(Surface.SEARCH, "a");
        assertEquals(1, d.count(Surface.HOME));
        assertEquals(1, d.count(Surface.SEARCH));
    }

    @Test public void eachUniquePostCountsOnce() {
        DailyQuota d = daily();
        assertTrue(d.record(Surface.HOME, "a"));
        assertFalse(d.record(Surface.HOME, "a"));
        assertEquals(1, d.count(Surface.HOME));
    }

    @Test public void countPersistsAcrossRelaunchAndResetsWhenTheLocalDateChanges() {
        DailyQuota first = daily();
        first.record(Surface.HOME, "a");
        first.record(Surface.HOME, "b");
        DailyQuota relaunched = daily(); // new process, same persisted store
        assertEquals(2, relaunched.count(Surface.HOME));
        today = "2026-12-05"; // clock moved past midnight: compared on read, no timers involved
        assertEquals(0, relaunched.count(Surface.HOME));
        assertTrue("a post counts again on a new day", relaunched.record(Surface.HOME, "a"));
        assertEquals(1, relaunched.count(Surface.HOME));
    }

    @Test public void clockMovingBackwardsAlsoResetsBecauseTheDateDiffers() {
        DailyQuota d = daily();
        d.record(Surface.SEARCH, "a");
        today = "2026-12-03";
        assertEquals(0, d.count(Surface.SEARCH));
    }

    @Test public void windowAdmitsOnlyTheRemainingQuota() {
        DailyQuota d = daily();
        QuotaWindow w = new QuotaWindow(d, 5);
        QuotaWindow.Result r = w.apply(Surface.HOME, 3, ids(1, 20));
        assertEquals(Arrays.asList("p1", "p2", "p3"), r.allowed);
        assertTrue(r.quotaReached);
        assertFalse("the last allowed post has only just been exposed: no end card yet", r.endReached);
        assertEquals(3, d.count(Surface.HOME));
    }

    @Test public void endCardOnlyAfterTheAppPagesBeyondTheLastAdmittedPost() {
        DailyQuota d = daily();
        QuotaWindow w = new QuotaWindow(d, 5);
        w.apply(Surface.HOME, 3, ids(1, 20));
        assertFalse("unchanged list re-emitted (refresh state etc.)", w.apply(Surface.HOME, 3, ids(1, 20)).endReached);
        QuotaWindow.Result paged = w.apply(Surface.HOME, 3, ids(1, 40));
        assertEquals(Arrays.asList("p1", "p2", "p3"), paged.allowed);
        assertTrue(paged.endReached);
        assertEquals(3, d.count(Surface.HOME));
    }

    @Test public void refreshCannotBypassTheQuota() {
        DailyQuota d = daily();
        QuotaWindow w = new QuotaWindow(d, 5);
        w.apply(Surface.HOME, 3, ids(1, 20));
        QuotaWindow.Result refreshed = w.apply(Surface.HOME, 3, ids(100, 140)); // brand new posts after pull-to-refresh
        assertTrue("nothing new is admitted", refreshed.allowed.isEmpty());
        assertTrue(refreshed.quotaReached);
        assertEquals(3, d.count(Surface.HOME));
    }

    @Test public void relaunchWithQuotaAlreadyUsedShowsOnlyTheEndCardImmediately() {
        QuotaWindow before = new QuotaWindow(daily(), 5);
        before.apply(Surface.HOME, 2, ids(1, 10));
        QuotaWindow after = new QuotaWindow(daily(), 5); // new process
        QuotaWindow.Result r = after.apply(Surface.HOME, 2, ids(50, 90));
        assertTrue(r.allowed.isEmpty());
        assertTrue(r.quotaReached);
        assertTrue("nothing to scroll through, the card may show at once", r.endReached);
    }

    @Test public void paginationAdmitsFurtherPostsUntilTheQuotaRunsOut() {
        DailyQuota d = daily();
        QuotaWindow w = new QuotaWindow(d, 5);
        assertEquals(5, w.apply(Surface.HOME, 12, ids(1, 20)).allowed.size());
        assertEquals(10, w.apply(Surface.HOME, 12, ids(1, 40)).allowed.size());
        QuotaWindow.Result last = w.apply(Surface.HOME, 12, ids(1, 60));
        assertEquals(12, last.allowed.size());
        assertTrue(last.quotaReached);
        assertFalse(last.endReached);
        assertTrue(w.apply(Surface.HOME, 12, ids(1, 80)).endReached);
    }

    @Test public void reEmittingAnUnchangedListAdmitsNothingNew() {
        // X re-emits the whole accumulated list on metadata-only state changes; that must not consume quota.
        DailyQuota d = daily();
        QuotaWindow w = new QuotaWindow(d, 5);
        assertEquals(5, w.apply(Surface.HOME, 12, ids(1, 20)).allowed.size());
        for (int i = 0; i < 4; i++) assertEquals(5, w.apply(Surface.HOME, 12, ids(1, 20)).allowed.size());
        assertEquals(5, d.count(Surface.HOME));
    }

    @Test public void tinyQuotaOfOne() {
        QuotaWindow.Result r = new QuotaWindow(daily(), 5).apply(Surface.SEARCH, 1, ids(1, 10));
        assertEquals(Arrays.asList("p1"), r.allowed);
        assertTrue(r.quotaReached);
    }

    @Test public void zeroMeansOff() {
        QuotaWindow.Result r = new QuotaWindow(daily(), 5).apply(Surface.HOME, 0, ids(1, 30));
        assertEquals(30, r.allowed.size());
        assertFalse(r.quotaReached);
        assertEquals(0, daily().count(Surface.HOME));
    }

    @Test public void aNewDayRestoresTheQuotaAndTheWindow() {
        DailyQuota d = daily();
        QuotaWindow w = new QuotaWindow(d, 5);
        w.apply(Surface.HOME, 2, ids(1, 10));
        today = "2026-12-05";
        QuotaWindow.Result r = w.apply(Surface.HOME, 2, ids(11, 30));
        assertEquals(Arrays.asList("p11", "p12"), r.allowed);
    }

    @Test public void homeAnimatesOncePerDayThenShowsTheStaticCardWithSuggestions() {
        DailyQuota d = daily();
        EndCardPolicy policy = new EndCardPolicy(store, d);
        EndCardPolicy.Plan first = policy.planFor(Surface.HOME);
        assertTrue(first.showCheckmark && first.animate && first.showWhoToFollow);
        EndCardPolicy.Plan second = policy.planFor(Surface.HOME);
        assertTrue(second.showCheckmark && !second.animate && second.showWhoToFollow);
        EndCardPolicy.Plan afterRelaunch = new EndCardPolicy(store, daily()).planFor(Surface.HOME);
        assertFalse("the animation date is persisted", afterRelaunch.animate);
        today = "2026-12-05";
        assertTrue("animates again on the next day", policy.planFor(Surface.HOME).animate);
    }

    @Test public void searchIsTextOnlyWithNoAnimationCheckmarkOrSuggestions() {
        EndCardPolicy.Plan p = new EndCardPolicy(store, daily()).planFor(Surface.SEARCH);
        assertFalse(p.showCheckmark);
        assertFalse(p.animate);
        assertFalse(p.showWhoToFollow);
        assertNull("the Search card never spends the Home animation", store.animationDate());
    }
}
