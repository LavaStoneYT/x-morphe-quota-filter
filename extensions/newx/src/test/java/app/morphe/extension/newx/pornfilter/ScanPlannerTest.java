package app.morphe.extension.newx.pornfilter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

public class ScanPlannerTest {
    private static PostSnapshot snap(String s) {
        return PostSnapshotParser.parse(s);
    }

    private static ScanPlanner.PostLookup lookup(PostSnapshot... posts) {
        Map<String, PostSnapshot> m = new HashMap<>();
        for (PostSnapshot p : posts) m.put(p.id, p);
        return m::get;
    }

    @Test public void quotedAndParentAreContextAndComponentsInTheirOwnRight() {
        PostSnapshot parent = snap(Fixtures.item(Fixtures.canonical("55", "parent words", "null",
                Fixtures.video("700", 90_000)), null, null));
        PostSnapshot item = snap(Fixtures.item(
                Fixtures.canonical("100", "reply words", "55", Fixtures.image("11", "https://pbs.twimg.com/media/a.jpg")),
                Fixtures.canonical("200", "quoted words", "null", Fixtures.image("12", "https://pbs.twimg.com/media/b.jpg")), null));
        ScanPlan plan = ScanPlanner.plan(item, lookup(parent));

        assertEquals(Arrays.asList("reply words", "quoted words", "parent words"), plan.localTexts);
        Set<String> keys = plan.requiredKeys();
        assertTrue(keys.contains("t:100") && keys.contains("t:200") && keys.contains("t:55"));
        assertTrue(keys.contains("i:11") && keys.contains("i:12"));
        assertTrue(keys.contains("v:700:s0:std") && keys.contains("v:700:s1:std"));

        String ctx = plan.textTasks.get(0).context;
        assertTrue(ctx.contains("reply words") && ctx.contains("QUOTED POST:\nquoted words") && ctx.contains("PARENT POST"));
        assertTrue(ctx.contains("parent words"));
        // the quoted post, scanned as its own component, sees only itself
        assertEquals("POST:\nquoted words", plan.textTasks.get(1).context);
    }

    @Test public void parentIsOnlyUsedWhenAlreadyLoaded() {
        PostSnapshot item = snap(Fixtures.item(Fixtures.canonical("100", "reply", "55"), null, null));
        ScanPlan plan = ScanPlanner.plan(item, lookup());
        assertEquals(Arrays.asList("reply"), plan.localTexts);
        assertEquals(1, plan.textTasks.size());
        assertFalse(plan.requiredKeys().contains("t:55"));
    }

    @Test public void aPostThatAlsoAppearsOnItsOwnSharesCacheKeys() {
        String quotedCanonical = Fixtures.canonical("200", "shared", "null", Fixtures.image("12", "https://pbs.twimg.com/media/b.jpg"));
        ScanPlan quoting = ScanPlanner.plan(snap(Fixtures.item(Fixtures.canonical("100", "outer", "null"), quotedCanonical, null)), lookup());
        ScanPlan standalone = ScanPlanner.plan(snap(Fixtures.item(quotedCanonical, null, null)), lookup());
        assertTrue(quoting.requiredKeys().containsAll(standalone.requiredKeys()));
        assertEquals("t:200", standalone.textTasks.get(0).cacheKey);
    }

    @Test public void videoSectionsAndStartQuestionKeys() {
        for (Object[] c : new Object[][] {{59_000L, 1, 0}, {90_000L, 2, 0}, {120_000L, 2, 2}, {300_000L, 1, 0}}) {
            long duration = (Long) c[0];
            ScanPlan plan = ScanPlanner.plan(snap(Fixtures.item(
                    Fixtures.canonical("1", "", "null", Fixtures.video("55", duration)), null, null)), lookup());
            assertEquals("tasks for " + duration, c[1], plan.videoTasks.size());
            long startKeys = plan.requiredKeys().stream().filter(k -> k.endsWith(":start")).count();
            assertEquals("start keys for " + duration, (long) (Integer) c[2], startKeys);
        }
        ScanPlan p120 = ScanPlanner.plan(snap(Fixtures.item(
                Fixtures.canonical("1", "", "null", Fixtures.video("55", 120_000)), null, null)), lookup());
        assertTrue(p120.requiredKeys().containsAll(Arrays.asList(
                "v:55:s0:std", "v:55:s0:start", "v:55:s1:std", "v:55:s1:start")));
        assertEquals(Arrays.asList("std", "start"), p120.videoTasks.get(0).questionIds());
    }

    @Test public void gifIsOneClipWithItsOwnKey() {
        ScanPlan plan = ScanPlanner.plan(snap(Fixtures.item(Fixtures.canonical("1", "", "null", Fixtures.gif("77")), null, null)), lookup());
        assertEquals(1, plan.videoTasks.size());
        assertTrue(plan.requiredKeys().contains("v:77:s0:std"));
    }

    @Test public void nullItemYieldsEmptyPlan() {
        ScanPlan plan = ScanPlanner.plan(null, lookup());
        assertTrue(plan.requiredKeys().isEmpty());
        assertNull(null);
    }
}
