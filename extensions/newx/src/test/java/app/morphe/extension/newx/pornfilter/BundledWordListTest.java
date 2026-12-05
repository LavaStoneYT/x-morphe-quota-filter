package app.morphe.extension.newx.pornfilter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

/** Quality gates for the bundled list: self-match, obfuscation, benign text, hygiene. */
public class BundledWordListTest {
    private static final WordList WL = WordList.loadBundled();
    private static final KeywordMatcher M = WordList.bundledMatcher();

    private static String firstFailures(List<String> failures) {
        return failures.size() + " failure(s), first: " + failures.subList(0, Math.min(15, failures.size()));
    }

    @Test public void listIsLargeAndMultilingual() {
        assertTrue("entries=" + WL.entries.size(), WL.entries.size() >= 5000);
        Set<String> langs = new HashSet<>();
        for (WordEntry e : WL.entries) langs.add(e.lang);
        assertTrue("langs=" + langs, langs.size() >= 15);
        for (String l : new String[] {"en", "es", "pt", "fr", "de", "it", "ru", "tr", "id", "ar", "ja", "ko", "zh", "hi"}) {
            assertTrue("missing language " + l, langs.contains(l));
        }
        assertTrue(WL.allowlist.size() >= 300);
    }

    @Test public void entriesAreWellFormedAndUnique() {
        Set<String> seen = new HashSet<>();
        List<String> bad = new ArrayList<>();
        for (WordEntry e : WL.entries) {
            String norm = TextNormalizer.normalizeEntry(e.pattern);
            if (norm.isEmpty() || !seen.add(e.lang + "|" + norm)) bad.add(e.lang + ":" + e.pattern);
        }
        assertEquals(firstFailures(bad), 0, bad.size());
    }

    @Test public void listIsAdultOnly() {
        // Generic guard words only: the list must never carry age-related terms of any kind.
        String[] banned = {"teen", "teens", "child", "children", "kid", "kids", "minor", "minors", "underage", "schoolgirl", "schoolboy"};
        List<String> bad = new ArrayList<>();
        for (WordEntry e : WL.entries) {
            String padded = " " + TextNormalizer.normalizeEntry(e.pattern) + " ";
            for (String b : banned) if (padded.contains(" " + b + " ")) bad.add(e.pattern);
        }
        assertEquals(firstFailures(bad), 0, bad.size());
    }

    @Test public void everyEntryMatchesItselfAfterNormalisation() {
        List<String> failures = new ArrayList<>();
        for (WordEntry e : WL.entries) {
            MatchResult r = M.match(e.pattern);
            boolean matched = e.tier == WordEntry.Tier.EXPLICIT ? r.isHit() : (r.explicit || !r.suggestive.isEmpty());
            if (!matched) failures.add(e.tier + ":" + e.lang + ":" + e.pattern);
        }
        assertEquals(firstFailures(failures), 0, failures.size());
    }

    private static String dotted(String w) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < w.length(); i++) {
            if (i > 0) sb.append('.');
            sb.append(w.charAt(i));
        }
        return sb.toString();
    }

    private static String spaced(String w) {
        return dotted(w).replace('.', ' ');
    }

    private static String leet(String w) {
        return w.replace('a', '4').replace('e', '3').replace('i', '1').replace('o', '0').replace('s', '5');
    }

    /** True when some token of the text is purely digits: such tokens are deliberately never de-leeted. */
    private static boolean hasPureNumberToken(String text) {
        for (String t : text.split(" ")) if (t.matches("\\d+")) return true;
        return false;
    }

    private static String fullwidth(String w) {
        StringBuilder sb = new StringBuilder();
        for (char c : w.toCharArray()) sb.append(c >= 'a' && c <= 'z' ? (char) (c - 'a' + 0xFF41) : c);
        return sb.toString();
    }

    @Test public void obfuscatedVariantsOfSingleWordExplicitEntriesMatch() {
        List<String> failures = new ArrayList<>();
        int tested = 0;
        for (WordEntry e : WL.entries) {
            String w = e.pattern;
            if (!"en".equals(e.lang) || e.tier != WordEntry.Tier.EXPLICIT) continue;
            if (!w.matches("[a-z]{4,}") || w.matches(".*(.)\\1\\1.*")) continue; // single ASCII word, no native triple letters
            tested++;
            String last = w.substring(w.length() - 1);
            String[][] variants = {
                    {"UPPER", w.toUpperCase()}, {"dotted", dotted(w)}, {"spaced", spaced(w)},
                    {"leet", leet(w)}, {"fullwidth", fullwidth(w)}, {"elongated", w + last + last + last + last},
                    {"in-sentence", "omg look at this " + w.toUpperCase() + " lol"}};
            for (String[] v : variants) {
                if (!M.match(v[1]).isHit()) failures.add(v[0] + ":" + w);
            }
        }
        assertTrue("tested=" + tested, tested >= 50);
        assertEquals(firstFailures(failures), 0, failures.size());
    }

    @Test public void obfuscatedVariantsOfTwoWordExplicitEntriesMatch() {
        List<String> failures = new ArrayList<>();
        int tested = 0;
        for (WordEntry e : WL.entries) {
            if (!"en".equals(e.lang) || e.tier != WordEntry.Tier.EXPLICIT) continue;
            if (!e.pattern.matches("[a-z]{3,} [a-z]{3,}") || e.pattern.matches(".*(.)\\1\\1.*")) continue;
            tested++;
            String w = e.pattern;
            String[] parts = w.split(" ");
            String last = w.substring(w.length() - 1);
            String[][] variants = {
                    {"UPPER", w.toUpperCase()}, {"leet", leet(w)}, {"fullwidth", fullwidth(w)},
                    {"elongated", w + last + last + last + last}, {"dash", parts[0] + " - " + parts[1]},
                    {"wide-gap", parts[0] + "    " + parts[1]}, {"in-sentence", "look!! " + w.toUpperCase() + " right now"}};
            for (String[] v : variants) {
                if ("leet".equals(v[0]) && hasPureNumberToken(v[1])) continue;
                if (!M.match(v[1]).isHit()) failures.add(v[0] + ":" + w);
            }
        }
        assertTrue("tested=" + tested, tested >= 100);
        assertEquals(firstFailures(failures), 0, failures.size());
    }

    private static final String[] BENIGN = {
            // medical
            "Breast cancer screening saves lives, book a mammogram", "Her breast cancer was caught early",
            "Prostate cancer checks are available this week", "Testicular cancer is highly treatable",
            "Sex education should be evidence based", "Sexual health clinics offer free testing",
            "The doctor explained how the penis and bladder are connected", "Erectile dysfunction affects millions of men",
            "Vaginal birth after cesarean is safe for most women", "Cervical cancer screening starts at 25",
            "Breastfeeding support group meets on Tuesdays", "A new study on sperm whales and their calls",
            // news
            "The sex offender registry was updated today", "Police arrested a man over a sexual assault case",
            "Court hears sex trafficking case against the ring", "Sexual harassment complaints rose last year",
            "The film is rated R for nudity and violence", "The museum shows nude paintings by Renoir",
            "Pussy Riot members were detained in Moscow", "Sexual orientation is protected under the new law",
            "Parliament debates the porn age verification law", "Lawmakers discuss sex discrimination rules",
            // sport
            "He swims breaststroke and butterfly", "The shuttlecock flew past the net", "A tough match, hard on crime talk aside",
            "Essex beat Sussex by six wickets", "Middlesex University won the cup", "Scunthorpe United won 2-1 on Saturday",
            "The cockpit was spotless before takeoff", "Peacock feathers shimmered in the sun", "Hancock scored twice in the second half",
            // cooking
            "Grill the chicken breast for six minutes each side", "Spotted dick with custard is a classic pudding",
            "Duck breast with orange sauce", "Magna cum laude graduate gives speech", "Cocktail hour starts at six",
            "Naked cake with fresh berries for the wedding", "Nude lipstick shade swatches for fall",
            "Turkey breast sandwich with cranberry", "Roast the cocks... of garlic until golden",
            // geography and names
            "Essex, Sussex, Wessex and Middlesex are old English counties", "Penistone is a market town in South Yorkshire",
            "Cockburn Harbour sits on Middle Caicos", "Dickson City is in Pennsylvania", "Assam tea is brewed strong",
            "Cumbria and Cumberland have lovely lakes", "Titusville is on Florida's space coast", "Anglo-Saxon history in Wessex",
            "Moby Dick by Herman Melville", "Dick Van Dyke turned 100", "Philip K Dick wrote Ubik",
            "Sextons Creek and Sexsmith are small towns", "Cummings Street closes for repairs", "Analytics dashboards for teams",
            "The classic car show passes by the bass shop", "Assassin's Creed gets a new release date",
            // food porn / photography / geography strips
            "Food porn of the day: the best ramen in Tokyo", "Cabin porn photography from the Alps", "Gear porn: my desk setup",
            "Strip malls in Texas are changing", "Comic strips from the nineties", "The Gaza Strip humanitarian update",
            "Las Vegas Strip hotel deals this weekend", "The landing strip at the airport reopens", "LED strips for under cabinet lighting",
            // everyday words that merely contain risky letters
            "Our adult education program starts Monday", "Adults only after nine pm at the restaurant", "Thanks for the retweet, great thread",
            "Sussex Police released a statement", "The Grand Old Opry", "Mixed doubles final at the tennis open",
            // other languages, benign
            "El cáncer de mama es tratable si se detecta a tiempo", "Debate sobre educación sexual en la escuela",
            "Le cancer du sein progresse moins vite", "Au sein de l'équipe, tout le monde est motivé", "Il cancro al seno si previene con controlli",
            "Brustkrebs Vorsorge ist wichtig", "Sexualaufklärung in Schulen wird diskutiert", "Peito de frango grelhado com arroz",
            "Рак груди лечится на ранней стадии", "Это голая правда о ценах", "Meme kanseri taraması ücretsiz", "Kanker payudara bisa dicegah",
            "الأنجلو سكسونية في التاريخ", "سرطان الثدي يمكن علاجه", "性教育很重要", "乳腺癌筛查可以挽救生命", "性教育の授業が始まります",
            "성교육 시간입니다", "มะเร็งเต้านม ตรวจได้ฟรี", "स्तन कैंसर की जांच करवाएं"};

    @Test public void benignTextNeverMatches() {
        List<String> failures = new ArrayList<>();
        for (String s : BENIGN) {
            MatchResult r = M.match(s);
            if (r.isHit()) failures.add(s + "  => explicit=" + r.explicit + " suggestive=" + r.suggestive);
        }
        assertEquals(firstFailures(failures), 0, failures.size());
    }

    @Test public void clearlyExplicitMultilingualSamplesHit() {
        String[] hits = {"free porn videos", "watch live sex cams now", "dm me for nudes", "link in bio for nudes",
                "SIKIŞ İZLE", "порно видео бесплатно", "videos porno gratis", "film porno gratuit", "エロ動画を見る", "야동 사이트 추천",
                "bokep indo viral", "\u0641\u064E\u064A\u062F\u064A\u0648 \u0633\u0643\u0633"};
        List<String> misses = new ArrayList<>();
        for (String s : hits) if (!M.match(s).isHit()) misses.add(s);
        assertEquals(firstFailures(misses), 0, misses.size());
        assertFalse(M.match("just a normal day at the office").isHit());
    }
}
