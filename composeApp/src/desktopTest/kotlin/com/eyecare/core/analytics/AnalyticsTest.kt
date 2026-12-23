package com.eyecare.core.analytics

import kotlin.test.Test
import kotlin.test.assertEquals

class AnalyticsTest {

    @Test
    fun `daily engagement summary event properties`() {
        val event = AnalyticsEvent.DailyEngagementSummary(
            date = "2025-05-20",
            completedRoutines = 4,
            scheduledRoutines = 5,
            completionRate = 0.8f,
            activeDaysCount = 5,
            bannerClicksAquaLid = 2,
            bannerClicksBlueShield = 1,
            bannerClicksErgoStand = 0,
            appLaunchesToday = 3,
        )
        assertEquals("daily_engagement_summary", event.name)
        assertEquals("2025-05-20", event.properties["date"])
        assertEquals(4, event.properties["completed_routines"])
        assertEquals(5, event.properties["scheduled_routines"])
        assertEquals(0.8f, event.properties["completion_rate"])
        assertEquals(5, event.properties["active_days_count"])
        assertEquals(2, event.properties["banner_clicks_aqualid"])
        assertEquals(1, event.properties["banner_clicks_blueshield"])
        assertEquals(0, event.properties["banner_clicks_ergostand"])
        assertEquals(3, event.properties["app_launches_today"])
    }

    @Test
    fun `filtered analytics tracker respects flags`() {
        class RecordingTracker : AnalyticsTracker {
            val tracked = mutableListOf<AnalyticsEvent>()
            override fun track(event: AnalyticsEvent) {
                tracked.add(event)
            }
        }

        val recorder = RecordingTracker()
        val filtered = FilteredAnalyticsTracker(recorder)

        filtered.track(AnalyticsEvent.ExerciseCompleted)
        filtered.track(AnalyticsEvent.DailyEngagementSummary("2025-05-20", 1, 1, 1f, 1, 0, 0, 0, 1))

        assertEquals(2, recorder.tracked.size)
    }
}
