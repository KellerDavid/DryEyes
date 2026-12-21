package com.eyecare.analytics

import com.posthog.kmp.PostHogConfig
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.api.logs.Logger
import io.opentelemetry.api.logs.Severity
import io.opentelemetry.exporter.otlp.http.logs.OtlpHttpLogRecordExporter
import io.opentelemetry.sdk.logs.SdkLoggerProvider
import io.opentelemetry.sdk.logs.export.BatchLogRecordProcessor
import io.opentelemetry.sdk.resources.Resource
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * A dedicated logger whose lines are exported to PostHog Logs over OTLP/HTTP. Only lines emitted
 * through [PostHogLogs] leave the machine; the app's other output is untouched. Uses the same
 * POSTHOG_PROJECT_TOKEN / POSTHOG_HOST build settings as [initPostHog]. With no token this is a no-op,
 * and nothing here can fail or stall the app: records are batched and sent in the background.
 */
object PostHogLogs {
    private val provider: SdkLoggerProvider? by lazy { createProvider() }
    private val logger: Logger? by lazy { provider?.get("dryeyes-desktop") }

    fun info(message: String, vararg attributes: Pair<String, String>) = emit(Severity.INFO, message, attributes)

    fun warn(message: String, vararg attributes: Pair<String, String>) = emit(Severity.WARN, message, attributes)

    fun error(message: String, vararg attributes: Pair<String, String>) = emit(Severity.ERROR, message, attributes)

    private fun emit(severity: Severity, message: String, attributes: Array<out Pair<String, String>>) {
        try {
            val builder = logger?.logRecordBuilder() ?: return
            builder.setSeverity(severity).setSeverityText(severity.name).setBody(message)
            attributes.forEach { (key, value) -> builder.setAttribute(AttributeKey.stringKey(key), value) }
            builder.emit()
        } catch (e: Exception) {
            System.err.println("PostHog log emit failed: ${e.message}")
        }
    }

    private fun createProvider(): SdkLoggerProvider? {
        val token = PostHogBuildConfig.PROJECT_TOKEN
        if (token.isBlank()) return null // initPostHog() already reports the missing token.
        return try {
            val host = PostHogBuildConfig.HOST.ifBlank { PostHogConfig.HOST_EU }.trimEnd('/')
            val exporter = OtlpHttpLogRecordExporter.builder()
                .setEndpoint("$host/i/v1/logs")
                .addHeader("Authorization", "Bearer $token")
                .setTimeout(Duration.ofSeconds(3))
                .build()
            val resource = Resource.getDefault().merge(
                Resource.create(Attributes.of(AttributeKey.stringKey("service.name"), "dryeyes-desktop")),
            )
            val loggerProvider = SdkLoggerProvider.builder()
                .setResource(resource)
                .addLogRecordProcessor(BatchLogRecordProcessor.builder(exporter).build())
                .build()
            // Flush only at shutdown, with a short bound so quitting is never held up.
            Runtime.getRuntime().addShutdownHook(
                Thread {
                    try {
                        loggerProvider.forceFlush().join(2, TimeUnit.SECONDS)
                        loggerProvider.shutdown().join(1, TimeUnit.SECONDS)
                    } catch (_: Exception) {
                    }
                },
            )
            loggerProvider
        } catch (e: Exception) {
            System.err.println("PostHog logs setup failed: ${e.message}")
            null
        }
    }
}
