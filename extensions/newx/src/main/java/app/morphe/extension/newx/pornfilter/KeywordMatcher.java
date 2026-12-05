package app.morphe.extension.newx.pornfilter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Offline matcher for the bundled keyword/phrase/sentence list. Explicit entries hide on a single
 * hit; suggestive entries need at least two distinct, non-overlapping hits in the same text item.
 * Matching runs on whole words (a space is the boundary), tolerates a few inflection suffixes, and
 * first masks allowlisted benign phrases so e.g. "breast cancer" never counts.
 */
public final class KeywordMatcher {
    private static final Set<String> SUFFIXES = new HashSet<>(Arrays.asList("s", "es", "ed", "ing", "er", "ers", "ies", "y"));

    private final List<WordEntry> kept;
    private final boolean[] noBoundary;
    private final AhoCorasick preserving;
    private final AhoCorasick folded;
    private final List<List<Integer>> prePatternToEntries;
    private final List<List<Integer>> foldPatternToEntries;
    private final AhoCorasick allowPreserving;
    private final AhoCorasick allowFolded;
    private final List<String> allowPre;
    private final List<String> allowFold;

    private KeywordMatcher(List<WordEntry> kept, boolean[] noBoundary,
                           AhoCorasick preserving, List<List<Integer>> prePatternToEntries,
                           AhoCorasick folded, List<List<Integer>> foldPatternToEntries,
                           AhoCorasick allowPreserving, List<String> allowPre,
                           AhoCorasick allowFolded, List<String> allowFold) {
        this.kept = kept;
        this.noBoundary = noBoundary;
        this.preserving = preserving;
        this.prePatternToEntries = prePatternToEntries;
        this.folded = folded;
        this.foldPatternToEntries = foldPatternToEntries;
        this.allowPreserving = allowPreserving;
        this.allowPre = allowPre;
        this.allowFolded = allowFolded;
        this.allowFold = allowFold;
    }

    public static KeywordMatcher build(List<WordEntry> entries, List<String> allowlist) {
        List<WordEntry> kept = new ArrayList<>();
        List<String> normalized = new ArrayList<>();
        List<Boolean> nb = new ArrayList<>();
        for (WordEntry e : entries) {
            String p = TextNormalizer.normalizeEntry(e.pattern);
            boolean noSpace = TextNormalizer.hasNoSpaceScript(p);
            int cps = p.codePointCount(0, p.length());
            boolean emojiOnly = !p.isEmpty() && p.codePoints().noneMatch(Character::isLetterOrDigit);
            if (p.isEmpty() || (!noSpace && !emojiOnly && cps < 3) || (noSpace && cps < 2)) continue; // too short to be safe
            kept.add(new WordEntry(e.tier, e.lang, p));
            normalized.add(p);
            nb.add(noSpace);
        }
        boolean[] noBoundary = new boolean[kept.size()];
        for (int i = 0; i < noBoundary.length; i++) noBoundary[i] = nb.get(i);

        Map<String, List<Integer>> preMap = new HashMap<>();
        Map<String, List<Integer>> foldMap = new HashMap<>();
        for (int i = 0; i < normalized.size(); i++) {
            String p = normalized.get(i);
            preMap.computeIfAbsent(p, k -> new ArrayList<>()).add(i);
            if (TextNormalizer.isAscii(p)) foldMap.computeIfAbsent(p, k -> new ArrayList<>()).add(i);
        }
        List<String> prePatterns = new ArrayList<>(preMap.keySet());
        List<String> foldPatterns = new ArrayList<>(foldMap.keySet());
        List<List<Integer>> preLists = new ArrayList<>();
        for (String p : prePatterns) preLists.add(preMap.get(p));
        List<List<Integer>> foldLists = new ArrayList<>();
        for (String p : foldPatterns) foldLists.add(foldMap.get(p));

        List<String> allowPre = new ArrayList<>();
        List<String> allowFold = new ArrayList<>();
        for (String a : allowlist) {
            String p = TextNormalizer.normalizeEntry(a);
            if (p.isEmpty()) continue;
            if (!allowPre.contains(p)) allowPre.add(p);
            if (TextNormalizer.isAscii(p) && !allowFold.contains(p)) allowFold.add(p);
        }
        return new KeywordMatcher(kept, noBoundary,
                AhoCorasick.build(prePatterns), preLists,
                AhoCorasick.build(foldPatterns), foldLists,
                AhoCorasick.build(allowPre), allowPre,
                AhoCorasick.build(allowFold), allowFold);
    }

    /** Number of entries kept after validation (too-short entries are dropped). */
    public int size() {
        return kept.size();
    }

    public MatchResult match(String text) {
        if (text == null || text.isEmpty()) return MatchResult.NONE;
        boolean explicit = false;
        Set<String> bestSuggestive = Collections.emptySet();
        for (TextNormalizer.View view : TextNormalizer.views(text)) {
            String masked = maskAllowlisted(view);
            ViewHits hits = scan(view, masked);
            explicit |= hits.explicit;
            if (explicit) return new MatchResult(true, hits.suggestive);
            if (hits.suggestive.size() > bestSuggestive.size()) bestSuggestive = hits.suggestive;
        }
        return new MatchResult(false, bestSuggestive);
    }

    private static final class ViewHits {
        boolean explicit;
        Set<String> suggestive = Collections.emptySet();
    }

    private static final class Span {
        final int start;
        final int end;
        final String pattern;

        Span(int start, int end, String pattern) {
            this.start = start;
            this.end = end;
            this.pattern = pattern;
        }
    }

    private String maskAllowlisted(TextNormalizer.View view) {
        AhoCorasick ac = view.folded ? allowFolded : allowPreserving;
        List<String> pats = view.folded ? allowFold : allowPre;
        if (pats.isEmpty()) return view.text;
        char[] chars = view.text.toCharArray();
        String text = view.text;
        ac.search(text, (p, s, e) -> {
            boolean noSpace = TextNormalizer.hasNoSpaceScript(pats.get(p));
            if (boundaryOk(text, s, e, noSpace, false)) {
                for (int i = s; i < e; i++) chars[i] = ' ';
            }
        });
        return new String(chars);
    }

    private ViewHits scan(TextNormalizer.View view, String masked) {
        AhoCorasick ac = view.folded ? folded : preserving;
        List<List<Integer>> map = view.folded ? foldPatternToEntries : prePatternToEntries;
        ViewHits result = new ViewHits();
        List<Span> suggestive = new ArrayList<>();
        ac.search(masked, (p, s, e) -> {
            for (int entryIndex : map.get(p)) {
                boolean nb = noBoundary[entryIndex];
                if (!boundaryOk(masked, s, e, nb, !nb)) continue;
                WordEntry entry = kept.get(entryIndex);
                if (entry.tier == WordEntry.Tier.EXPLICIT) result.explicit = true;
                else suggestive.add(new Span(s, e, entry.pattern));
            }
        });
        if (!result.explicit && !suggestive.isEmpty()) result.suggestive = bestDistinctNonOverlapping(suggestive);
        return result;
    }

    /** Interval scheduling by earliest end, keeping each distinct pattern at most once. */
    private static Set<String> bestDistinctNonOverlapping(List<Span> spans) {
        spans.sort((a, b) -> a.end != b.end ? Integer.compare(a.end, b.end) : Integer.compare(b.start, a.start));
        Set<String> chosen = new LinkedHashSet<>();
        int lastEnd = -1;
        for (Span sp : spans) {
            if (sp.start >= lastEnd && !chosen.contains(sp.pattern)) {
                chosen.add(sp.pattern);
                lastEnd = sp.end;
            }
        }
        return chosen;
    }

    private static boolean boundaryOk(String text, int start, int end, boolean noBoundary, boolean allowSuffix) {
        if (noBoundary) return true;
        if (start > 0 && text.charAt(start - 1) != ' ') return false;
        if (end >= text.length() || text.charAt(end) == ' ') return true;
        if (!allowSuffix) return false;
        int stop = text.indexOf(' ', end);
        String rest = stop < 0 ? text.substring(end) : text.substring(end, stop);
        return SUFFIXES.contains(rest);
    }
}
