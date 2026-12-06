package app.morphe.extension.newx.pornfilter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PostSnapshotParserTest {
    @Test public void readsIdTextRepliedIdAndRelatedPosts() {
        String s = Fixtures.item(
                Fixtures.canonical("100", "main text", "55"),
                Fixtures.canonical("200", "quoted text", "null"),
                Fixtures.canonical("300", "original text", "null"));
        PostSnapshot p = PostSnapshotParser.parse(s);
        assertNotNull(p);
        assertEquals("100", p.id);
        assertEquals("main text", p.text);
        assertEquals("55", p.repliedPostId);
        assertEquals("200", p.quoted.id);
        assertEquals("quoted text", p.quoted.text);
        assertNull(p.quoted.repliedPostId);
        assertEquals("300", p.reposted.id);
    }

    @Test public void nullQuotedAndRepostedStayNull() {
        PostSnapshot p = PostSnapshotParser.parse(Fixtures.item(Fixtures.canonical("1", "hello", "null"), null, null));
        assertNull(p.quoted);
        assertNull(p.reposted);
        assertNull(p.repliedPostId);
    }

    @Test public void textWithBracketsEmoticonsAndLabelsLookalikesIsSlicedByLabelsNotBrackets() {
        String tricky = "wow :) [not closed ( and ), media=[fake]] done";
        PostSnapshot p = PostSnapshotParser.parse(Fixtures.item(Fixtures.canonical("1", tricky, "null"), null, null));
        assertTrue(p.text.startsWith("wow :) [not closed"));
        assertEquals("1", p.id);
    }

    @Test public void readsImagesVideosAndGifsWithVariants() {
        String s = Fixtures.item(Fixtures.canonical("9", "pics", "null",
                Fixtures.image("11", "https://pbs.twimg.com/media/aaa.jpg"),
                Fixtures.video("12", 90_000),
                Fixtures.gif("13")), null, null);
        PostSnapshot p = PostSnapshotParser.parse(s);
        assertEquals(3, p.media.size());
        MediaRef img = p.media.get(0);
        assertEquals(MediaRef.Kind.IMAGE, img.kind);
        assertEquals("11", img.mediaId);
        assertEquals("https://pbs.twimg.com/media/aaa.jpg", img.imageUrl);
        MediaRef vid = p.media.get(1);
        assertEquals(MediaRef.Kind.VIDEO, vid.kind);
        assertEquals(90_000, vid.durationMs);
        assertEquals(3, vid.variants.size());
        assertEquals("https://video.twimg.com/v/12/small.mp4", vid.smallestMp4().url);
        MediaRef gif = p.media.get(2);
        assertEquals(MediaRef.Kind.GIF, gif.kind);
        assertEquals(-1, gif.durationMs);
        assertEquals("https://video.twimg.com/tweet_video/13.mp4", gif.smallestMp4().url);
    }

    @Test public void garbageAndNullGiveNull() {
        assertNull(PostSnapshotParser.parse(null));
        assertNull(PostSnapshotParser.parse("Trend(name=hello)"));
    }
}
