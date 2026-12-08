package app.crimera.patches.newx.timeline.pornfilter

import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.timeline.newXTimelineFilterPatch
import app.crimera.patches.newx.timeline.pipeline.newXTimelineContextPatch
import app.crimera.patches.newx.timeline.postfilter.newXTimelineTextModelAdapterPatch
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.customScreen
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.patch.bytecodePatch

/**
 * Opt-in. A thin patch: the offline word list, the Gemini/Cloudflare scanning, caching and fail-closed rules all live
 * in the extension (the `pornfilter` package). It installs the shared hooks and the text accessors, and registers the settings
 * screen (whose registration is the extension's signal that this patch was applied).
 */
@Suppress("unused")
val pornTriggerFilterPatch =
    bytecodePatch(
        name = "NewX: Porn-trigger filter",
        description = "Hides posts, comments and quoted/replied-to posts that may be explicit, nude or sexually suggestive. Posts are sent to Google and Cloudflare for scanning.",
        default = false,
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(newXTimelineTextModelAdapterPatch, newXTimelineFilterPatch, newXTimelineContextPatch)

        newXSettings {
            category(Categories.CONTENT) {
                customScreen(
                    id = "newx.content.porn_filter",
                    strings = settingStrings("piko_newx_porn_filter"),
                    order = 420,
                    fragmentClassDescriptor =
                        "Lapp/morphe/extension/newx/pornfilter/android/PornFilterFragment;",
                    iconResourceName = "ic_vector_filter",
                )
            }
        }
    }
