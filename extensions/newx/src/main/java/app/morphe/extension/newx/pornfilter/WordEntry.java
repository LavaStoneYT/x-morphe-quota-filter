package app.morphe.extension.newx.pornfilter;

/** One bundled keyword/phrase/sentence entry. Tier E hides on a single hit, tier S needs two distinct hits. */
public final class WordEntry {
    public enum Tier { EXPLICIT, SUGGESTIVE }

    public final Tier tier;
    public final String lang;
    public final String pattern;

    public WordEntry(Tier tier, String lang, String pattern) {
        this.tier = tier;
        this.lang = lang;
        this.pattern = pattern;
    }
}
