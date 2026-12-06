package app.morphe.extension.newx.pornfilter;

/** Builds strings shaped like the 12.41 data-class toString output (field names verified against the APK). */
final class Fixtures {
    private Fixtures() {}

    static String image(String mediaId, String url) {
        return "MediaContentImage(mediaId=" + mediaId + ", imageUrl=" + url
                + ", originalImgHeight=1200, originalImgWidth=900, sourceInfo=null, isDownloadable=true, altText=null)";
    }

    static String video(String mediaId, long durationMs) {
        return "MediaContentVideo(mediaId=" + mediaId + ", durationMillis=" + durationMs
                + ", previewImage=https://pbs.twimg.com/ext_tw_video_thumb/" + mediaId + "/pu/img/p.jpg, variants=["
                + "MediaVariant(url=https://video.twimg.com/v/" + mediaId + "/big.mp4, bitRate=2176000, contentType=video/mp4), "
                + "MediaVariant(url=https://video.twimg.com/v/" + mediaId + "/small.mp4, bitRate=256000, contentType=video/mp4), "
                + "MediaVariant(url=https://video.twimg.com/v/" + mediaId + "/pl.m3u8, bitRate=0, contentType=application/x-mpegURL)], viewCount=10)";
    }

    static String gif(String mediaId) {
        return "MediaContentGif(mediaId=" + mediaId + ", aspectRatio=1.5, previewUrl=https://pbs.twimg.com/tweet_video_thumb/" + mediaId
                + ".jpg, variants=[MediaVariant(url=https://video.twimg.com/tweet_video/" + mediaId + ".mp4, bitRate=0, contentType=video/mp4)])";
    }

    static String canonical(String id, String text, String repliedPostId, String... media) {
        return "CanonicalPost(id=" + id + ", text=" + text + ", timestamp=1700000000, media=[" + String.join(", ", media)
                + "], entityList=[], author=User(id=7, name=Someone (verified)), legacyCard=null, selfThreadId=null, repliedPostId="
                + repliedPostId + ", inlineActionEntry=null, displayTextRange=null, notePost=null, communityNote=null)";
    }

    /** A timeline item: UrtTimelinePost(postResult=ContextualPost(canonicalPost=..., quotedPost=..., rePostedPost=...)). */
    static String item(String canonical, String quotedCanonicalOrNull, String repostedCanonicalOrNull) {
        return "UrtTimelinePost(postResult=ContextualPost(canonicalPost=" + canonical
                + ", quotedPost=" + (quotedCanonicalOrNull == null ? "null" : "ContextualPost(canonicalPost=" + quotedCanonicalOrNull + ", quotedPost=null, rePostedPost=null)")
                + ", rePostedPost=" + (repostedCanonicalOrNull == null ? "null" : "ContextualPost(canonicalPost=" + repostedCanonicalOrNull + ", quotedPost=null, rePostedPost=null)")
                + ", tweetInterstitial=null, mediaVisibilityResults=null), sortIndex=99, entryId=tweet-1)";
    }
}
