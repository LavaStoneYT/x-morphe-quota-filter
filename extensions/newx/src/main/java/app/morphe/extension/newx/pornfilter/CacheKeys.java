package app.morphe.extension.newx.pornfilter;

/** Persistent P(yes) cache keys. Raw model probabilities are cached, never decisions, so threshold changes need no rescan. */
public final class CacheKeys {
    public static final String Q_STANDARD = "std";
    public static final String Q_START = "start";

    private CacheKeys() {}

    public static String text(String postId) {
        return "t:" + postId;
    }

    public static String image(String mediaId) {
        return "i:" + mediaId;
    }

    public static String video(String mediaId, int section, String questionId) {
        return "v:" + mediaId + ":s" + section + ":" + questionId;
    }
}
