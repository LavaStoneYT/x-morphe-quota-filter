package app.morphe.extension.newx.pornfilter;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Everything that must be known about one timeline item before it may be shown. */
public final class ScanPlan {
    public static final class TextTask {
        public final String cacheKey;
        public final String postId;
        public final String context;

        TextTask(String cacheKey, String postId, String context) {
            this.cacheKey = cacheKey;
            this.postId = postId;
            this.context = context;
        }
    }

    public static final class ImageTask {
        public final String cacheKey;
        public final String mediaId;
        public final String url;
        public final String context;

        ImageTask(String cacheKey, String mediaId, String url, String context) {
            this.cacheKey = cacheKey;
            this.mediaId = mediaId;
            this.url = url;
            this.context = context;
        }
    }

    /** One model request: a video section plus one or two questions (standard, and start-of-video for 120 s videos). */
    public static final class VideoTask {
        public final MediaRef media;
        public final VideoRouting.Section section;
        public final String context;

        VideoTask(MediaRef media, VideoRouting.Section section, String context) {
            this.media = media;
            this.section = section;
            this.context = context;
        }

        public List<String> questionIds() {
            List<String> q = new ArrayList<>(2);
            q.add(CacheKeys.Q_STANDARD);
            if (section.askStartQuestion) q.add(CacheKeys.Q_START);
            return q;
        }

        public String cacheKey(String questionId) {
            return CacheKeys.video(media.mediaId, section.index, questionId);
        }
    }

    public final List<String> localTexts = new ArrayList<>();
    public final List<TextTask> textTasks = new ArrayList<>();
    public final List<ImageTask> imageTasks = new ArrayList<>();
    public final List<VideoTask> videoTasks = new ArrayList<>();

    /** Every cache key whose P(yes) is needed (all must be present and below threshold to show the item). */
    public Set<String> requiredKeys() {
        Set<String> keys = new LinkedHashSet<>();
        for (TextTask t : textTasks) keys.add(t.cacheKey);
        for (ImageTask t : imageTasks) keys.add(t.cacheKey);
        for (VideoTask t : videoTasks) for (String q : t.questionIds()) keys.add(t.cacheKey(q));
        return keys;
    }
}
