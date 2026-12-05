package app.morphe.extension.newx.pornfilter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import app.morphe.extension.newx.pornfilter.WordEntry.Tier;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class KeywordMatcherTest {
    private static WordEntry e(String p) { return new WordEntry(Tier.EXPLICIT, "en", p); }
    private static WordEntry s(String p) { return new WordEntry(Tier.SUGGESTIVE, "en", p); }

    private static KeywordMatcher matcher(List<WordEntry> entries, String... allow) {
        return KeywordMatcher.build(entries, Arrays.asList(allow));
    }

    private static final KeywordMatcher M = matcher(Arrays.asList(
            e("porn"), e("blowjob"), e("anal sex"), e("send nudes"),
            s("boobs"), s("big boobs"), s("nude"), s("naked"), s("breast"), s("sex"),
            s("\uD83C\uDF46"), s("\uD83D\uDCA6"), // eggplant, sweat drops
            e("\u30A8\u30ED\u52D5\u753B")),       // Japanese: no spaces between words
            "breast cancer", "naked eye", "sex education");

    @Test public void explicitEntryHidesOnSingleMatch() {
        assertTrue(M.match("free porn videos").isHit());
    }

    @Test public void suggestiveEntryAloneDoesNotHide() {
        assertFalse(M.match("she posted a nude painting review").isHit());
    }

    @Test public void twoDistinctSuggestiveEntriesHide() {
        assertTrue(M.match("naked and nude pics").isHit());
    }

    @Test public void sameSuggestiveEntryTwiceCountsOnce() {
        assertFalse(M.match("nude nude nude").isHit());
    }

    @Test public void overlappingSuggestiveEntriesCountOnce() {
        // "big boobs" and "boobs" overlap on the same span: one mention, not two.
        assertFalse(M.match("big boobs").isHit());
    }

    @Test public void matchesOnWordBoundariesOnly() {
        assertFalse(M.match("Essex and Sussex and unisex").isHit());
        assertFalse(M.match("pornography documentary").isHit()); // "porn" is not a whole word here
    }

    @Test public void leftBoundaryPreventsMatchInsideLongerWord() {
        // "banal sex" contains the explicit entry "anal sex" but starts mid-word.
        assertFalse(M.match("a banal sex scene in the novel").isHit());
        assertFalse(M.match("please resend nudes").isHit());
        assertTrue(M.match("please send nudes").isHit());
    }

    @Test public void tolerantOfCommonSuffixes() {
        assertTrue(M.match("blowjobs").isHit());
    }

    @Test public void allowlistNeutralisesBenignContexts() {
        assertFalse(M.match("breast cancer screening and the naked eye").isHit());
        assertFalse(M.match("sex education in schools, naked eye test").isHit());
        assertTrue(M.match("breast cancer awareness, naked and nude").isHit());
    }

    @Test public void caseAndLeetAndSpacingTricks() {
        for (String t : new String[] {"PORN", "p0rn", "p.o.r.n", "p o r n", "p-o-r-n", "P_O_R_N"}) {
            assertTrue("should match: " + t, M.match(t).isHit());
        }
    }

    @Test public void elongatedLettersMatch() {
        for (String t : new String[] {"poooorn", "pornnnn", "bloooowjob", "blowjobbbb"}) {
            assertTrue("should match: " + t, M.match(t).isHit());
        }
    }

    @Test public void fullwidthAndLookalikeLetters() {
        assertTrue(M.match("\uFF50\uFF4F\uFF52\uFF4E").isHit());        // fullwidth "porn"
        assertTrue(M.match("p\u043Ern").isHit());                        // Cyrillic o inside a Latin word
    }

    @Test public void emojiShorthandNeedsTwoSignals() {
        assertFalse(M.match("dinner tonight \uD83C\uDF46").isHit());
        assertTrue(M.match("\uD83C\uDF46\uD83D\uDCA6").isHit());
    }

    @Test public void noSpaceScriptsMatchWithoutBoundaries() {
        assertTrue(M.match("\u3053\u306E\u30A8\u30ED\u52D5\u753B\u3092\u898B\u3066").isHit());
    }

    @Test public void phrasesMatchAcrossLeetAndSpacing() {
        assertTrue(M.match("s3nd nud3s pls").isHit());
        assertTrue(M.match("anal   sex").isHit());
    }

    @Test public void arabicKeepsWordBoundaries() {
        KeywordMatcher ar = matcher(Arrays.asList(
                new WordEntry(Tier.EXPLICIT, "ar", "\u0633\u0643\u0633")), new String[0]);
        // The standalone word hits; "Saxon" (\u0633\u0643\u0633\u0648\u0646\u064A\u0629) contains the same letters but is a different word.
        assertTrue(ar.match("\u0641\u064A\u062F\u064A\u0648 \u0633\u0643\u0633").isHit());
        assertFalse(ar.match("\u0627\u0644\u0623\u0646\u062C\u0644\u0648 \u0633\u0643\u0633\u0648\u0646\u064A\u0629").isHit());
    }

    @Test public void allowlistedPhrasesInNoSpaceScriptsStillMask() {
        // Korean: "sex education" (\uC131\uAD50\uC721) contains the suggestive term "intercourse" (\uC131\uAD50).
        KeywordMatcher ko = matcher(Arrays.asList(
                new WordEntry(Tier.SUGGESTIVE, "ko", "\uC131\uAD50"),
                new WordEntry(Tier.SUGGESTIVE, "ko", "\uC74C\uB780")), "\uC131\uAD50\uC721");
        assertFalse(ko.match("\uC131\uAD50\uC721\uC740 \uC911\uC694\uD569\uB2C8\uB2E4 \uC74C\uB780").isHit());
        assertTrue(ko.match("\uC131\uAD50 \uC74C\uB780").isHit());
    }

    @Test public void emptyAndNullAreSafe() {
        assertFalse(M.match("").isHit());
        assertFalse(M.match(null).isHit());
        assertEquals(Collections.emptySet(), M.match("hello world").suggestive);
    }
}
