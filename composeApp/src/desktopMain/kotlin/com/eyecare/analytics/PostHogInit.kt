package com.eyecare.analytics

import com.posthog.kmp.PostHog
import com.posthog.kmp.PostHogConfig
import com.posthog.kmp.PostHogContext

/**
 * Configures PostHog once, at startup. The token and host come from the build-time
 * POSTHOG_PROJECT_TOKEN / POSTHOG_HOST settings (see build.gradle.kts), never from source.
 * Everything else reaches the client through the static `com.posthog.kmp.PostHog` object.
 */
fun initPostHog() {
    val token = PostHogBuildConfig.PROJECT_TOKEN
    if (token.isBlank()) {
        val message = "POSTHOG_PROJECT_TOKEN variable required by PostHog is missing or un-configured, " +
            "this causes events to be silently missed. This error stops appearing once POSTHOG_PROJECT_TOKEN is configured"
        // A jpackage-launched (packaged) app is production: stay a no-op. Anything else is a dev run.
        if (System.getProperty("jpackage.app-path") == null) throw IllegalStateException(message)
        return
    }
    val host = PostHogBuildConfig.HOST.ifBlank { PostHogConfig.HOST_EU }
    try {
        PostHog.setup(
            config = PostHogConfig(token) {
                this.host = host
                // Global handler for uncaught exceptions (the SDK's own mechanism).
                errorTracking {
                    autoCapture = true
                    inAppIncludes = listOf("com.eyecare")
                }
            },
            context = PostHogContext(),
        )
    } catch (e: Exception) {
        System.err.println("PostHog setup failed: ${e.message}")
    }
}
