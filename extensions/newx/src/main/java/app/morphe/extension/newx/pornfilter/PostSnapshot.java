package app.morphe.extension.newx.pornfilter;

import java.util.ArrayList;
import java.util.List;

/** The text, media and relations of one post, plus the posts it quotes/reposts. */
public final class PostSnapshot {
    public final String id;
    public final String text;
    public final List<MediaRef> media;
    /** Id of the post this one replies to, or null. */
    public final String repliedPostId;
    public PostSnapshot quoted;
    public PostSnapshot reposted;

    public PostSnapshot(String id, String text, List<MediaRef> media, String repliedPostId) {
        this.id = id;
        this.text = text == null ? "" : text;
        this.media = media == null ? new ArrayList<>() : media;
        this.repliedPostId = repliedPostId;
    }
}
