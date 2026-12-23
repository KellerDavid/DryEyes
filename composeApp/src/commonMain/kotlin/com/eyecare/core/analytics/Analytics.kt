package com.eyecare.core.analytics

/** Product events from section 3.8 of the architecture plan. */
sealed class AnalyticsEvent(val name: String, val properties: Map<String, Any> = emptyMap()) {
    data class RoutineSaved(val activeDays: Int) : AnalyticsEvent("routine_saved", mapOf("active_days" to activeDays))
    data object ReminderShown : AnalyticsEvent("reminder_shown")
    data class ReminderSnoozed(val minutes: Int) : AnalyticsEvent("reminder_snoozed", mapOf("minutes" to minutes))
    data object ReminderDismissed : AnalyticsEvent("reminder_dismissed")
    data class ExerciseStarted(val fromReminder: Boolean) : AnalyticsEvent("exercise_started", mapOf("from_reminder" to fromReminder))
    data object ExerciseCompleted : AnalyticsEvent("exercise_completed")
    data class ExerciseCancelled(val atStep: Int) : AnalyticsEvent("exercise_cancelled", mapOf("at_step" to atStep))
    data class DailyEngagementSummary(
        val date: String,
        val completedRoutines: Int,
        val scheduledRoutines: Int,
        val completionRate: Float,
        val activeDaysCount: Int,
        val bannerClicksAquaLid: Int,
        val bannerClicksBlueShield: Int,
        val bannerClicksErgoStand: Int,
        val appLaunchesToday: Int,
    ) : AnalyticsEvent(
        "daily_engagement_summary",
        mapOf(
            "date" to date,
            "completed_routines" to completedRoutines,
            "scheduled_routines" to scheduledRoutines,
            "completion_rate" to completionRate,
            "active_days_count" to activeDaysCount,
            "banner_clicks_aqualid" to bannerClicksAquaLid,
            "banner_clicks_blueshield" to bannerClicksBlueShield,
            "banner_clicks_ergostand" to bannerClicksErgoStand,
            "app_launches_today" to appLaunchesToday,
        ),
    )
}

object AnalyticsConfig {
    val isGranularEnabled: Boolean
        get() {
            val env = System.getenv("DRYEYES_GRANULAR_ANALYTICS") ?: System.getProperty("dryeyes.granular.analytics")
            return env?.lowercase() != "false" && env != "0"
        }

    val isSummaryEnabled: Boolean
        get() {
            val env = System.getenv("DRYEYES_SUMMARY_ANALYTICS") ?: System.getProperty("dryeyes.summary.analytics")
            return env?.lowercase() != "false" && env != "0"
        }
}

/**
 * Analytics must never affect core behaviour: implementations swallow their own errors
 * and work offline. A PostHog-backed implementation can be dropped in later.
 */
interface AnalyticsTracker {
    fun track(event: AnalyticsEvent)
}

class FilteredAnalyticsTracker(
    private val delegate: AnalyticsTracker,
) : AnalyticsTracker {
    override fun track(event: AnalyticsEvent) {
        when (event) {
            is AnalyticsEvent.DailyEngagementSummary -> {
                if (AnalyticsConfig.isSummaryEnabled) delegate.track(event)
            }
            else -> {
                if (AnalyticsConfig.isGranularEnabled) delegate.track(event)
            }
        }
    }
}

/** MVP default: nothing leaves the device. */
object NoOpAnalyticsTracker : AnalyticsTracker {
    override fun track(event: AnalyticsEvent) = Unit
}
