package app.morphe.extension.newx.pornfilter;

import java.util.ArrayList;
import java.util.List;

/** One image, GIF or video attached to a post, as read from the post model's toString. */
public final class MediaRef {
    public enum Kind { IMAGE, VIDEO, GIF }

    /** A downloadable rendition. bitRate is 0 for images/unknown. */
    public static final class Variant {
        public final String url;
        public final long bitRate;
        public final String contentType;

        public Variant(String url, long bitRate, String contentType) {
            this.url = url;
            this.bitRate = bitRate;
            this.contentType = contentType;
        }
    }

    public final Kind kind;
    public final String mediaId;
    public final String imageUrl;
    /** Duration in milliseconds, or -1 when unknown (GIFs, missing field). */
    public final long durationMs;
    public final List<Variant> variants;

    public MediaRef(Kind kind, String mediaId, String imageUrl, long durationMs, List<Variant> variants) {
        this.kind = kind;
        this.mediaId = mediaId;
        this.imageUrl = imageUrl;
        this.durationMs = durationMs;
        this.variants = variants;
    }

    /** Smallest MP4 rendition (cheapest to download and within model limits); null if only HLS exists. */
    public Variant smallestMp4() {
        Variant best = null;
        for (Variant v : variants) {
            if (v.contentType == null || !v.contentType.toLowerCase().contains("mp4")) continue;
            if (best == null || (v.bitRate > 0 && (best.bitRate <= 0 || v.bitRate < best.bitRate))) best = v;
        }
        return best;
    }

    public static List<Variant> none() {
        return new ArrayList<>();
    }
}
