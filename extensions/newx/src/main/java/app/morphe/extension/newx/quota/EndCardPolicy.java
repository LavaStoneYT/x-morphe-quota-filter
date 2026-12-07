package app.morphe.extension.newx.quota;

/** What the end card shows. Home: check mark + message, animated once per day, then static, plus the native "Who to follow". Search: message only. */
public final class EndCardPolicy {
    public static final class Plan {
        public final boolean showCheckmark;
        public final boolean animate;
        public final boolean showWhoToFollow;

        Plan(boolean showCheckmark, boolean animate, boolean showWhoToFollow) {
            this.showCheckmark = showCheckmark;
            this.animate = animate;
            this.showWhoToFollow = showWhoToFollow;
        }
    }

    private final QuotaStore store;
    private final DailyQuota daily;

    public EndCardPolicy(QuotaStore store, DailyQuota daily) {
        this.store = store;
        this.daily = daily;
    }

    /** Decides the variant and, for the Home animation, persists that today's animation has been spent. */
    public synchronized Plan planFor(Surface surface) {
        if (surface == Surface.SEARCH) return new Plan(false, false, false);
        String today = daily.today();
        boolean animate = !today.equals(store.animationDate());
        if (animate) store.setAnimationDate(today);
        return new Plan(true, animate, true);
    }
}
