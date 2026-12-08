package app.crimera.patches.newx.timeline.quota

import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.timeline.newXTimelineFilterPatch
import app.crimera.patches.newx.timeline.pipeline.newXTimelineContextPatch
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.customScreen
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.patch.bytecodePatch

/**
 * Opt-in. A thin patch: all logic lives in the extension (the `PipelineStage` class and the `quota` package). It only makes sure the
 * shared timeline hook and the timeline-context hook are installed, and registers the settings screen, whose
 * registration is also how the extension knows this patch was applied.
 */
@Suppress("unused")
val dailyPostQuotaPatch =
    bytecodePatch(
        name = "NewX: Daily post quota",
        description = "Limits how many posts you can scroll per day on Home and on Search, then shows a \"You've reached the end\" card.",
        default = false,
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(newXTimelineFilterPatch, newXTimelineContextPatch)

        newXSettings {
            category(Categories.CONTENT) {
                customScreen(
                    id = "newx.content.daily_quota",
                    strings = settingStrings("piko_newx_daily_quota"),
                    order = 410,
                    fragmentClassDescriptor =
                        "Lapp/morphe/extension/newx/quota/android/DailyQuotaFragment;",
                    iconResourceName = "ic_vector_filter",
                )
            }
        }
    }
