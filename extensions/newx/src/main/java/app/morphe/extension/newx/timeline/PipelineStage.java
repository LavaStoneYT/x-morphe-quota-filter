package app.morphe.extension.newx.timeline;

import app.morphe.extension.newx.pornfilter.PornFilterEngine;
import app.morphe.extension.newx.pornfilter.PostSnapshot;
import app.morphe.extension.newx.pornfilter.PostSnapshotParser;
import app.morphe.extension.newx.pornfilter.ScanPlanner;
import app.morphe.extension.newx.quota.QuotaWindow;
import app.morphe.extension.newx.quota.Surface;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * List-level stage that runs after the built-in timeline filters: first the porn-trigger filter (hidden posts leave
 * the list and never count), then the daily quota window. Pure list-in/list-out so it is unit-testable; everything
 * Android-specific (settings, threads, overlay) sits behind {@link Host}.
 */
final class PipelineStage {
    /** Runtime services; production wiring lives in {@link TimelinePipeline}. */
    interface Host {
        /** The porn-trigger filter engine, or null when that patch is not applied. */
        PornFilterEngine filterEngine();

        /** The quota window, or null when the quota patch is not applied. */
        QuotaWindow quotaWindow();

        int quotaFor(Surface surface);

        /** False on the UI thread: scans are then only started, never waited for. */
        boolean mayBlock();

        long scanWaitMs();

        /** Side effect: show or hide the end card for a surface. */
        void endCard(Surface surface, boolean show);

        /** A post was flagged by the filter (never called for posts that are merely still being scanned). */
        default void flagged(String postId, String snippet) {
        }
    }

    /** List helpers that production backs with NewXTimelineFilter (immutable-list rebuild, Who-to-follow id check). */
    interface ListOps {
        Object rebuild(List<Object> items);

        boolean isWhoToFollow(String entryId);
    }

    private PipelineStage() {}

    /** Returns the new item list, or null when nothing changed. */
    static List<Object> run(List<Object> top, TimelineModelAccess access, Host host, ListOps ops, String timelineTypeName) {
        PornFilterEngine engine = host.filterEngine();
        Surface surface = Surface.of(timelineTypeName);
        QuotaWindow window = host.quotaWindow();
        boolean quotaOn = window != null && surface != null && host.quotaFor(surface) > 0;
        if (engine == null && !quotaOn) return null;

        // 1. snapshots of every post, including module children, so parents can be looked up among loaded data
        Map<String, PostSnapshot> byId = new HashMap<>();
        Map<Object, PostSnapshot> snapshotOf = new java.util.IdentityHashMap<>();
        for (Object item : top) {
            if (access.isPost(item)) remember(item, access, byId, snapshotOf);
            else if (access.isModule(item)) {
                for (Object child : postsOfModule(item, access)) remember(child, access, byId, snapshotOf);
            }
        }
        ScanPlanner.PostLookup lookup = byId::get;

        // 2. porn-trigger filter: start every scan first, wait once for the whole batch, then decide
        Map<Object, Boolean> visible = new java.util.IdentityHashMap<>();
        if (engine != null) {
            for (PostSnapshot s : snapshotOf.values()) engine.evaluate(s, lookup, false);
            if (host.mayBlock()) engine.awaitPending(host.scanWaitMs());
            for (Map.Entry<Object, PostSnapshot> e : snapshotOf.entrySet()) {
                PornFilterEngine.Decision d = engine.evaluate(e.getValue(), lookup, false);
                visible.put(e.getKey(), d.visible());
                if (d.verdict == PornFilterEngine.Verdict.HIDE_LOCAL || d.verdict == PornFilterEngine.Verdict.HIDE_SCORE) {
                    host.flagged(e.getValue().id, e.getValue().text);
                }
            }
        }

        List<Object> kept = new ArrayList<>(top.size());
        boolean changed = false;
        for (Object item : top) {
            if (access.isPost(item)) {
                if (Boolean.FALSE.equals(visible.get(item))) {
                    changed = true;
                    continue;
                }
            } else if (access.isModule(item)) {
                boolean anyHidden = false;
                for (Object child : postsOfModule(item, access)) anyHidden |= Boolean.FALSE.equals(visible.get(child));
                if (anyHidden) { // a conversation containing a hidden post is dropped as a whole
                    changed = true;
                    continue;
                }
            }
            kept.add(item);
        }

        // 3. daily quota
        if (quotaOn) {
            List<Object> windowed = applyQuota(kept, access, host, ops, engine, snapshotOf, window, surface);
            if (windowed != null) {
                kept = windowed;
                changed = true;
            }
        } else if (surface != null && window != null) {
            host.endCard(surface, false);
        }
        return changed ? kept : null;
    }

    private static List<Object> applyQuota(List<Object> items, TimelineModelAccess access, Host host, ListOps ops,
                                           PornFilterEngine engine, Map<Object, PostSnapshot> snapshotOf,
                                           QuotaWindow window, Surface surface) {
        // One unit per top-level post, and one per conversation module (counted once, by its first post).
        // Posts the filter has ever hidden (even if revealed since) are never governed by, or counted toward, the quota.
        List<String> eligible = new ArrayList<>();
        Map<Object, String> unitId = new java.util.IdentityHashMap<>();
        for (Object item : items) {
            String id = null;
            if (access.isPost(item)) {
                id = idOf(item, access, snapshotOf);
            } else if (access.isModule(item)) {
                List<Object> posts = postsOfModule(item, access);
                if (!posts.isEmpty()) id = idOf(posts.get(0), access, snapshotOf);
            }
            if (id != null && engine != null && engine.wasHiddenByFilter(id)) id = null;
            if (id != null) {
                unitId.put(item, id);
                eligible.add(id);
            }
        }
        QuotaWindow.Result r = window.apply(surface, host.quotaFor(surface), eligible);
        java.util.Set<String> allowed = new java.util.HashSet<>(r.allowed);

        int lastAllowedUnit = -1;
        for (int i = 0; i < items.size(); i++) {
            String id = unitId.get(items.get(i));
            if (id != null && allowed.contains(id)) lastAllowedUnit = i;
        }
        List<Object> out = new ArrayList<>();
        Object whoToFollow = null;
        for (int i = 0; i < items.size(); i++) {
            Object item = items.get(i);
            String id = unitId.get(item);
            if (id != null) {
                if (allowed.contains(id)) out.add(item);
                continue;
            }
            if (access.isPost(item)) { // revealed post: not governed, never removed
                out.add(item);
                continue;
            }
            boolean wtf = access.isModule(item) && ops.isWhoToFollow(access.getModuleEntryId(item));
            if (wtf) {
                if (whoToFollow == null) whoToFollow = item;
                if (!r.quotaReached && i < lastAllowedUnit) out.add(item);
                continue;
            }
            if (i < lastAllowedUnit) out.add(item); // other items between allowed posts keep their place
        }
        if (r.quotaReached && surface == Surface.HOME && whoToFollow != null) out.add(whoToFollow);
        host.endCard(surface, r.endReached);
        return sameElements(out, items) ? null : out;
    }

    private static boolean sameElements(List<Object> a, List<Object> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (a.get(i) != b.get(i)) return false;
        return true;
    }

    private static void remember(Object item, TimelineModelAccess access, Map<String, PostSnapshot> byId, Map<Object, PostSnapshot> snapshotOf) {
        PostSnapshot snap = PostSnapshotParser.parse(String.valueOf(item));
        if (snap == null) { // unfamiliar toString shape: fall back to the typed accessors (text only)
            Object id = access.getPostId(item);
            Object replied = access.getPostRepliedPostId(item);
            String text = access.getPostText(item);
            snap = new PostSnapshot(id == null ? null : String.valueOf(id), text, null, replied == null ? null : String.valueOf(replied));
        }
        snapshotOf.put(item, snap);
        if (snap.id != null) byId.put(snap.id, snap);
    }

    private static String idOf(Object item, TimelineModelAccess access, Map<Object, PostSnapshot> snapshotOf) {
        Object id = access.getPostId(item);
        if (id != null) return String.valueOf(id);
        PostSnapshot s = snapshotOf.get(item);
        return s == null ? null : s.id;
    }

    /** The post objects inside a module (children may be wrapped in module items). */
    static List<Object> postsOfModule(Object module, TimelineModelAccess access) {
        List<Object> posts = new ArrayList<>();
        List<?> children = access.getModuleChildren(module);
        if (children == null) return posts;
        for (Object child : children) {
            Object inner = access.isModuleItem(child) ? access.getModuleItem(child) : child;
            if (inner != null && access.isPost(inner)) posts.add(inner);
        }
        return posts;
    }
}
