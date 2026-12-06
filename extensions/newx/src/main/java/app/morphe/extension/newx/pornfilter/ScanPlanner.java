package app.morphe.extension.newx.pornfilter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Builds the scan plan for one item. The quoted post, the reposted original and the parent (the post being
 * replied to, only when it is already loaded) are included twice over: as context in the item's own text request,
 * and as components in their own right, so a flagged quoted/parent post hides the quoting/replying item.
 * Components are keyed per post / media id, so a post that also appears on its own is scanned once.
 */
public final class ScanPlanner {
    /** Looks a post up among the data the app has already loaded; never fetches anything. */
    public interface PostLookup {
        PostSnapshot byId(String id);
    }

    private ScanPlanner() {}

    public static ScanPlan plan(PostSnapshot item, PostLookup lookup) {
        ScanPlan plan = new ScanPlan();
        if (item == null) return plan;
        PostSnapshot parent = item.repliedPostId != null && lookup != null ? lookup.byId(item.repliedPostId) : null;
        PostSnapshot quoted = item.quoted;
        PostSnapshot reposted = item.reposted;

        List<PostSnapshot> participants = new ArrayList<>();
        participants.add(item);
        if (quoted != null) participants.add(quoted);
        if (parent != null) participants.add(parent);
        if (reposted != null) participants.add(reposted);

        Set<String> seenPosts = new HashSet<>();
        Set<String> seenKeys = new HashSet<>();
        for (PostSnapshot p : participants) {
            if (p.id == null || !seenPosts.add(p.id)) continue;
            String context = p == item ? fullContext(item, quoted, parent) : ownContext(p);
            if (!p.text.isEmpty()) plan.localTexts.add(p.text);
            String textKey = CacheKeys.text(p.id);
            if (!p.text.isEmpty() && seenKeys.add(textKey)) plan.textTasks.add(new ScanPlan.TextTask(textKey, p.id, context));
            for (MediaRef m : p.media) addMedia(plan, m, context, seenKeys);
        }
        return plan;
    }

    private static void addMedia(ScanPlan plan, MediaRef m, String context, Set<String> seenKeys) {
        String id = m.mediaId != null ? m.mediaId : (m.imageUrl != null ? Integer.toHexString(m.imageUrl.hashCode()) : null);
        if (id == null) return;
        if (m.kind == MediaRef.Kind.IMAGE) {
            String key = CacheKeys.image(id);
            if (m.imageUrl != null && seenKeys.add(key)) plan.imageTasks.add(new ScanPlan.ImageTask(key, id, m.imageUrl, context));
            return;
        }
        MediaRef withId = m.mediaId != null ? m : new MediaRef(m.kind, id, m.imageUrl, m.durationMs, m.variants);
        for (VideoRouting.Section s : VideoRouting.sections(m.durationMs)) {
            ScanPlan.VideoTask task = new ScanPlan.VideoTask(withId, s, context);
            boolean fresh = false;
            for (String q : task.questionIds()) fresh |= seenKeys.add(task.cacheKey(q));
            if (fresh) plan.videoTasks.add(task);
        }
    }

    static String ownContext(PostSnapshot p) {
        return "POST:\n" + p.text;
    }

    static String fullContext(PostSnapshot item, PostSnapshot quoted, PostSnapshot parent) {
        StringBuilder sb = new StringBuilder("POST:\n").append(item.text);
        if (quoted != null) sb.append("\n\nQUOTED POST:\n").append(quoted.text);
        if (parent != null) sb.append("\n\nPARENT POST (this post replies to it):\n").append(parent.text);
        return sb.toString();
    }
}
