package app.morphe.extension.newx.timeline;

import app.morphe.extension.newx.pornfilter.android.FilterRuntime;

/** Remembers which timeline (the NewX TimelineType enum constant name) is being built on this thread. */
public final class TimelineContext {
    private static final ThreadLocal<String> TYPE = new ThreadLocal<>();

    private TimelineContext() {}

    /** Hook target: called at the start of the timeline Success constructor with its timelineType argument. */
    public static void set(Object timelineType) {
        TYPE.set(timelineType == null ? null : String.valueOf(timelineType));
        FilterRuntime.warmUpAsync(); // load the bundled keyword list off the critical path
    }

    static String current() {
        return TYPE.get();
    }
}
