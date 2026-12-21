package com.eyecare.analytics

import com.eyecare.core.analytics.AnalyticsEvent
import com.eyecare.core.analytics.AnalyticsTracker
import com.posthog.kmp.PostHog

/**
 * Forwards the app's product events to PostHog. The app has no accounts, so events use
 * PostHog's anonymous device-based distinct id. Analytics must never affect core behaviour.
 */
object PostHogAnalyticsTracker : AnalyticsTracker {
    override fun track(event: AnalyticsEvent) {
        try {
            PostHog.capture(event.name, event.properties)
        } catch (e: Exception) {
            System.err.println("PostHog capture failed: ${e.message}")
        }
    }
}
