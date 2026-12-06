package app.morphe.extension.newx.pornfilter;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a post's data from the {@code toString()} of the timeline item. The 12.41 data classes keep their
 * original field names in toString (verified against the APK), which avoids resolving obfuscated fields:
 * {@code CanonicalPost(id=, text=, timestamp=, media=, entityList=, ... repliedPostId=, ...)} nested in
 * {@code ContextualPost(canonicalPost=, quotedPost=, rePostedPost=, ...)}. Free text is sliced between
 * the neighbouring field labels, never by bracket matching, so emoticons and brackets in posts are safe.
 */
public final class PostSnapshotParser {
    private static final String CANONICAL = "CanonicalPost(id=";
    private static final Pattern MEDIA_START = Pattern.compile("MediaContent(Image|Video|Gif)\\(");
    private static final Pattern MEDIA_ID = Pattern.compile("mediaId=(\\d+)");
    private static final Pattern IMAGE_URL = Pattern.compile("imageUrl=([^,)\\s]+)");
    private static final Pattern DURATION = Pattern.compile("durationMillis=(\\d+)");
    private static final Pattern VARIANT = Pattern.compile("MediaVariant\\(([^)]*)\\)");

    private PostSnapshotParser() {}

    /** Returns null when the string holds no canonical post. */
    public static PostSnapshot parse(String item) {
        if (item == null) return null;
        int start = item.indexOf(CANONICAL);
        if (start < 0) return null;
        int[] end = new int[1];
        PostSnapshot main = readCanonical(item, start, end);
        if (main == null) return null;
        // Related posts are sequential outer fields: quotedPost first, then rePostedPost. The quoted value carries its
        // own nested "rePostedPost=" label, so the outer one is only searched for after the quoted block has ended.
        int[] after = {end[0]};
        main.quoted = readRelated(item, ", quotedPost=", after);
        main.reposted = readRelated(item, ", rePostedPost=", after);
        return main;
    }

    /** Reads the related post that follows {@code label} at or after {@code cursor[0]}; advances cursor past its value. */
    private static PostSnapshot readRelated(String s, String label, int[] cursor) {
        int at = s.indexOf(label, cursor[0]);
        if (at < 0) return null;
        int valueStart = at + label.length();
        if (s.startsWith("null", valueStart)) {
            cursor[0] = valueStart + 4;
            return null;
        }
        int open = s.indexOf('(', valueStart);
        int canonical = s.indexOf(CANONICAL, valueStart);
        // the related post must start right at the value, e.g. "ContextualPost(canonicalPost=CanonicalPost(id="
        if (open < 0 || canonical < 0 || canonical - valueStart > 40) return null;
        int close = matchingParen(s, open);
        if (close < 0) return null; // unbalanced beyond what we can safely skip: fail soft
        cursor[0] = close + 1;
        return readCanonical(s, canonical, new int[1]);
    }

    /** Index of the ')' matching the '(' at {@code open}, skipping each canonical post's free-text field by labels. */
    private static int matchingParen(String s, int open) {
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            if (s.startsWith(CANONICAL, i)) {
                int idEnd = s.indexOf(',', i);
                int ts = idEnd < 0 ? -1 : s.indexOf(", timestamp=", idEnd);
                if (ts < 0) return -1;
                depth++; // the '(' of "CanonicalPost("
                i = ts - 1; // jump over id and the free text
                continue;
            }
            char c = s.charAt(i);
            if (c == '(' || c == '[') {
                depth++;
            } else if (c == ')' || c == ']') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    private static PostSnapshot readCanonical(String s, int start, int[] endOut) {
        int idStart = start + CANONICAL.length();
        int idEnd = s.indexOf(',', idStart);
        int textLabel = idEnd < 0 ? -1 : s.indexOf(", text=", idEnd);
        int tsLabel = textLabel < 0 ? -1 : s.indexOf(", timestamp=", textLabel);
        if (tsLabel < 0) return null;
        String id = s.substring(idStart, idEnd).trim();
        String text = s.substring(textLabel + ", text=".length(), tsLabel);
        if ("null".equals(text)) text = "";
        int mediaLabel = s.indexOf(", media=", tsLabel);
        int entityLabel = mediaLabel < 0 ? -1 : s.indexOf(", entityList=", mediaLabel);
        List<MediaRef> media = new ArrayList<>();
        int cursor = tsLabel;
        if (entityLabel > 0) {
            media = parseMedia(s.substring(mediaLabel + ", media=".length(), entityLabel));
            cursor = entityLabel;
        }
        String replied = null;
        int repLabel = s.indexOf(", repliedPostId=", cursor);
        if (repLabel > 0) {
            int valStart = repLabel + ", repliedPostId=".length();
            int valEnd = s.indexOf(',', valStart);
            String v = (valEnd < 0 ? s.substring(valStart) : s.substring(valStart, valEnd)).trim();
            if (!v.isEmpty() && !"null".equals(v)) replied = v;
            cursor = valEnd < 0 ? s.length() : valEnd;
        }
        endOut[0] = cursor;
        return new PostSnapshot(id, text, media, replied);
    }

    static List<MediaRef> parseMedia(String list) {
        List<MediaRef> out = new ArrayList<>();
        Matcher m = MEDIA_START.matcher(list);
        List<int[]> starts = new ArrayList<>();
        List<String> kinds = new ArrayList<>();
        while (m.find()) {
            starts.add(new int[] {m.start()});
            kinds.add(m.group(1));
        }
        for (int i = 0; i < starts.size(); i++) {
            int from = starts.get(i)[0];
            int to = i + 1 < starts.size() ? starts.get(i + 1)[0] : list.length();
            String seg = list.substring(from, to);
            Matcher idm = MEDIA_ID.matcher(seg);
            String mediaId = idm.find() ? idm.group(1) : null;
            String kind = kinds.get(i);
            if ("Image".equals(kind)) {
                Matcher u = IMAGE_URL.matcher(seg);
                out.add(new MediaRef(MediaRef.Kind.IMAGE, mediaId, u.find() ? u.group(1) : null, -1, MediaRef.none()));
            } else {
                Matcher d = DURATION.matcher(seg);
                long duration = d.find() ? Long.parseLong(d.group(1)) : -1;
                out.add(new MediaRef("Video".equals(kind) ? MediaRef.Kind.VIDEO : MediaRef.Kind.GIF,
                        mediaId, null, duration, parseVariants(seg)));
            }
        }
        return out;
    }

    private static List<MediaRef.Variant> parseVariants(String seg) {
        List<MediaRef.Variant> out = new ArrayList<>();
        Matcher m = VARIANT.matcher(seg);
        while (m.find()) {
            String body = m.group(1);
            String url = field(body, "url");
            String bitRate = field(body, "bitRate");
            String type = field(body, "contentType");
            long br = 0;
            try {
                br = bitRate == null ? 0 : Long.parseLong(bitRate.trim());
            } catch (NumberFormatException ignored) {
                // keep 0: unknown bitrate
            }
            if (url != null) out.add(new MediaRef.Variant(url, br, type));
        }
        return out;
    }

    private static String field(String body, String name) {
        int at = body.indexOf(name + "=");
        if (at < 0) return null;
        int from = at + name.length() + 1;
        int to = body.indexOf(", ", from);
        return (to < 0 ? body.substring(from) : body.substring(from, to)).trim();
    }
}
