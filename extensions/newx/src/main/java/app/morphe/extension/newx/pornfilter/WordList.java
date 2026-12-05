package app.morphe.extension.newx.pornfilter;

import app.morphe.extension.newx.pornfilter.data.BundledWordListData;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The bundled keyword list, parsed from the generated {@link BundledWordListData} constants. */
public final class WordList {
    public final List<WordEntry> entries;
    public final List<String> allowlist;

    WordList(List<WordEntry> entries, List<String> allowlist) {
        this.entries = Collections.unmodifiableList(entries);
        this.allowlist = Collections.unmodifiableList(allowlist);
    }

    public static WordList loadBundled() {
        return parse(String.join("", BundledWordListData.ENTRY_CHUNKS), String.join("", BundledWordListData.ALLOW_CHUNKS));
    }

    static WordList parse(String entryTsv, String allowText) {
        List<WordEntry> entries = new ArrayList<>();
        for (String line : entryTsv.split("\n")) {
            if (line.isEmpty()) continue;
            String[] f = line.split("\t", 3);
            if (f.length != 3) throw new IllegalStateException("bad word list row: " + line);
            WordEntry.Tier tier = "E".equals(f[0]) ? WordEntry.Tier.EXPLICIT : WordEntry.Tier.SUGGESTIVE;
            entries.add(new WordEntry(tier, f[1], f[2]));
        }
        List<String> allow = new ArrayList<>();
        for (String line : allowText.split("\n")) {
            if (!line.isEmpty()) allow.add(line);
        }
        return new WordList(entries, allow);
    }

    /** Lazily built matcher over the bundled list (built once per process, off the UI thread). */
    public static KeywordMatcher bundledMatcher() {
        return Holder.MATCHER;
    }

    private static final class Holder {
        static final KeywordMatcher MATCHER = build();

        private static KeywordMatcher build() {
            WordList wl = loadBundled();
            return KeywordMatcher.build(wl.entries, wl.allowlist);
        }
    }
}
