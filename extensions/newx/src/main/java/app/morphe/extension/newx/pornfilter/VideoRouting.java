package app.morphe.extension.newx.pornfilter;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits a video into the sections that are sent to the model. Durations are rounded to the nearest second:
 * up to 60 s is one clip; over 60 s and up to 120 s is two sections split at 60 s; exactly 120 s additionally
 * asks the "start of a porn video" screening question on both sections; over 120 s is trimmed to the first
 * model-sized clip (60 s) exactly as for a single clip.
 */
public final class VideoRouting {
    public static final long MODEL_LIMIT_MS = 60_000L;

    public static final class Section {
        public final int index;
        public final long startMs;
        /** End of the section, or -1 for "to the end of the video". */
        public final long endMs;
        public final boolean askStartQuestion;

        Section(int index, long startMs, long endMs, boolean askStartQuestion) {
            this.index = index;
            this.startMs = startMs;
            this.endMs = endMs;
            this.askStartQuestion = askStartQuestion;
        }
    }

    private VideoRouting() {}

    public static long roundedSeconds(long durationMs) {
        return durationMs < 0 ? 0 : Math.round(durationMs / 1000.0);
    }

    public static List<Section> sections(long durationMs) {
        long sec = roundedSeconds(durationMs);
        List<Section> out = new ArrayList<>(2);
        if (sec <= 60) {
            out.add(new Section(0, 0, durationMs < 0 ? MODEL_LIMIT_MS : Math.min(durationMs, MODEL_LIMIT_MS), false));
        } else if (sec <= 120) {
            boolean start = sec == 120;
            out.add(new Section(0, 0, MODEL_LIMIT_MS, start));
            out.add(new Section(1, MODEL_LIMIT_MS, -1, start));
        } else {
            out.add(new Section(0, 0, MODEL_LIMIT_MS, false));
        }
        return out;
    }
}
