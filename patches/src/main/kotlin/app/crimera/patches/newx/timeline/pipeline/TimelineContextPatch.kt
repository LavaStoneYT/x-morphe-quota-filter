package app.crimera.patches.newx.timeline.pipeline

import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.timeline.NewXTimelineSuccessFingerprint
import app.crimera.patches.newx.timeline.newXTimelineFilterPatch
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.EXTENSION_PACKAGE
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.p0Register

private const val TIMELINE_CONTEXT_SET_DESCRIPTOR =
    "$EXTENSION_PACKAGE/timeline/TimelineContext;->set(Ljava/lang/Object;)V"

/**
 * Tells the extension which timeline is being built. The first constructor argument is the NewX `TimelineType` enum, so
 * the extension can tell Home (FOR_YOU / FOLLOWING) from Search (SEARCH_TOP / SEARCH_LATEST / SEARCH_MEDIA).
 * Inserted at index 0, so it always runs before the shared filter hook that is already installed in the same constructor.
 */
internal val newXTimelineContextPatch =
    bytecodePatch(default = false) {
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(newXTimelineFilterPatch)

        execute {
            val successConstructor =
                requireExactlyOne(
                    "NewX timeline success constructor (timeline context)",
                    NewXTimelineSuccessFingerprint.scopedMatchAll(),
                )
            val method = successConstructor.method
            // `p1` is the constructor's first argument: the timelineType enum.
            val typeRegister = method.p0Register + 1
            method.insertHook(index = 0, relocateBranchTargets = false) {
                invokeStatic(methodReference(TIMELINE_CONTEXT_SET_DESCRIPTOR), typeRegister)
            }
        }
    }
