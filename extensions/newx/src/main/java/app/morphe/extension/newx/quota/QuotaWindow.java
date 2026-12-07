package app.morphe.extension.newx.quota;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Decides which posts of a timeline may be rendered. At most {@code quota - count} new posts are admitted per day;
 * new posts are admitted in steps, and only when the list is first seen or the app has paginated (the accumulated
 * list grew), i.e. when the user has scrolled to the end of what was admitted. Re-emissions of an unchanged list
 * admit nothing, so refreshing cannot bypass the quota. Callers pass only posts that are eligible to be shown
 * (filter-hidden posts are excluded, so they are never counted).
 */
public final class QuotaWindow {
    public static final int DEFAULT_STEP = 5;

    public static final class Result {
        /** Ids that may stay in the rendered list, in list order. */
        public final List<String> allowed;
        /** True once the daily quota is used up. */
        public final boolean quotaReached;
        /** True when the end card may now be shown: quota used up, nothing newly admitted, and the user paged to the end. */
        public final boolean endReached;

        Result(List<String> allowed, boolean quotaReached, boolean endReached) {
            this.allowed = allowed;
            this.quotaReached = quotaReached;
            this.endReached = endReached;
        }
    }

    private static final class State {
        final Set<String> exposed = new LinkedHashSet<>();
        int lastSize = -1;
        String date;
    }

    private final DailyQuota daily;
    private final int step;
    private final Map<Surface, State> states = new EnumMap<>(Surface.class);

    public QuotaWindow(DailyQuota daily, int step) {
        this.daily = daily;
        this.step = Math.max(1, step);
    }

    public synchronized Result apply(Surface surface, int quota, List<String> eligibleIds) {
        if (quota <= 0) return new Result(new ArrayList<>(eligibleIds), false, false); // 0 = off
        State st = states.computeIfAbsent(surface, k -> new State());
        String today = daily.today();
        if (!today.equals(st.date)) {
            st.exposed.clear();
            st.lastSize = -1;
            st.date = today;
        }
        boolean first = st.lastSize < 0;
        boolean grew = !first && eligibleIds.size() > st.lastSize;
        st.lastSize = eligibleIds.size();

        int budget = (first || grew) ? step : 0;
        int room = quota - daily.count(surface);
        int admitted = 0;
        for (String id : eligibleIds) {
            if (budget <= 0 || room <= 0) break;
            if (st.exposed.contains(id)) continue;
            st.exposed.add(id);
            daily.record(surface, id);
            budget--;
            room--;
            admitted++;
        }
        List<String> allowed = new ArrayList<>();
        for (String id : eligibleIds) if (st.exposed.contains(id)) allowed.add(id);
        boolean reached = daily.reached(surface, quota);
        boolean end = reached && admitted == 0 && (first || grew);
        return new Result(allowed, reached, end);
    }
}
