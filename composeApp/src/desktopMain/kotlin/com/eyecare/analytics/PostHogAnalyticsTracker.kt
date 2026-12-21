package com.eyecare.analytics

import com.eyecare.core.analytics.AnalyticsEvent
import com.eyecare.core.analytics.AnalyticsTracker
import com.eyecare.core.analytics.FilteredAnalyticsTracker
import com.posthog.kmp.PostHog

private object RawPostHogAnalyticsTracker : AnalyticsTracker {
    override fun track(event: AnalyticsEvent) {
        try {
            PostHog.capture(event.name, event.properties)
        } catch (e: Exception) {
            System.err.println("PostHog capture failed: ${e.message}")
        }
    }
}

/**
 * Forwards the app's product events to PostHog, filtered by analytics configuration flags.
 */
object PostHogAnalyticsTracker : AnalyticsTracker by FilteredAnalyticsTracker(RawPostHogAnalyticsTracker)
