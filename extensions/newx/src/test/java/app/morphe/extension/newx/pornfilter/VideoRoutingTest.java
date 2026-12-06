package app.morphe.extension.newx.pornfilter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

public class VideoRoutingTest {
    private static List<VideoRouting.Section> s(double seconds) {
        return VideoRouting.sections(Math.round(seconds * 1000));
    }

    @Test public void upToSixtySecondsIsOneClip() {
        for (double sec : new double[] {1, 30, 59.4, 60, 60.4}) {
            List<VideoRouting.Section> sections = s(sec);
            assertEquals("duration " + sec, 1, sections.size());
            assertFalse(sections.get(0).askStartQuestion);
        }
    }

    @Test public void roundingIsToTheNearestSecond() {
        assertEquals(1, s(60.49).size());   // rounds to 60
        assertEquals(2, s(60.5).size());    // rounds to 61
    }

    @Test public void overSixtyUpToOneTwentyIsTwoSectionsSplitAtSixty() {
        for (double sec : new double[] {61, 90, 119}) {
            List<VideoRouting.Section> sections = s(sec);
            assertEquals("duration " + sec, 2, sections.size());
            assertEquals(0, sections.get(0).startMs);
            assertEquals(60_000, sections.get(0).endMs);
            assertEquals(60_000, sections.get(1).startMs);
            assertEquals(-1, sections.get(1).endMs); // to the end of the video
            assertFalse(sections.get(0).askStartQuestion);
            assertFalse(sections.get(1).askStartQuestion);
        }
    }

    @Test public void exactlyOneTwentyAfterRoundingAlsoAsksTheStartQuestionOnBothSections() {
        for (double sec : new double[] {119.5, 120, 120.49}) {
            List<VideoRouting.Section> sections = s(sec);
            assertEquals("duration " + sec, 2, sections.size());
            assertTrue(sections.get(0).askStartQuestion);
            assertTrue(sections.get(1).askStartQuestion);
        }
    }

    @Test public void overOneTwentyIsUnchangedSingleTrimmedClip() {
        for (double sec : new double[] {120.5, 121, 300, 3600}) {
            List<VideoRouting.Section> sections = s(sec);
            assertEquals("duration " + sec, 1, sections.size());
            assertEquals(60_000, sections.get(0).endMs);
            assertFalse(sections.get(0).askStartQuestion);
        }
    }

    @Test public void unknownDurationIsASingleClip() {
        List<VideoRouting.Section> sections = VideoRouting.sections(-1);
        assertEquals(1, sections.size());
        assertFalse(sections.get(0).askStartQuestion);
    }
}
