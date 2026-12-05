package app.morphe.extension.newx.pornfilter;

import java.util.Collections;
import java.util.Set;

/** Outcome of scanning one text item against the local list. */
public final class MatchResult {
    public static final MatchResult NONE = new MatchResult(false, Collections.emptySet());

    /** True when at least one explicit entry matched. */
    public final boolean explicit;
    /** Distinct, non-overlapping suggestive patterns that matched (best view). */
    public final Set<String> suggestive;

    public MatchResult(boolean explicit, Set<String> suggestive) {
        this.explicit = explicit;
        this.suggestive = suggestive;
    }

    /** Hide rule: one explicit hit, or at least two distinct suggestive hits in the same item. */
    public boolean isHit() {
        return explicit || suggestive.size() >= 2;
    }
}
