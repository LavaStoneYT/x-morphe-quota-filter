package app.morphe.extension.newx.quota;

/** Quota surfaces: Home (For You + Following share one counter) and Search (its own counter). */
public enum Surface {
    HOME, SEARCH;

    /**
     * Maps the NewX {@code TimelineType} enum constant name (verified against 12.41.0) to a quota surface,
     * or null for timelines the quota does not apply to (profiles, lists, replies, bookmarks, ...).
     */
    public static Surface of(String timelineTypeName) {
        if (timelineTypeName == null) return null;
        switch (timelineTypeName) {
            case "FOR_YOU":
            case "FOLLOWING":
            case "RANKED_FOLLOWING":
                return HOME;
            case "SEARCH_TOP":
            case "SEARCH_LATEST":
            case "SEARCH_MEDIA":
                return SEARCH;
            default:
                return null;
        }
    }
}
