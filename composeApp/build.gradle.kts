import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// PostHog settings: process environment first, then this module's .env (both optional).
fun posthogSetting(name: String): String {
    System.getenv(name)?.takeIf { it.isNotBlank() }?.let { return it }
    val envFile = file(".env")
    if (!envFile.exists()) return ""
    return envFile.readLines()
        .map { it.trim() }
        .firstOrNull { it.startsWith("$name=") }
        ?.substringAfter("=")?.trim()?.trim('"', '\'')
        .orEmpty()
}

val generatePostHogConfig by tasks.registering {
    val token = posthogSetting("POSTHOG_PROJECT_TOKEN")
    val host = posthogSetting("POSTHOG_HOST")
    val outputDir = layout.buildDirectory.dir("generated/posthog")
    inputs.property("token", token)
    inputs.property("host", host)
    outputs.dir(outputDir)
    doLast {
        val file = outputDir.get().asFile.resolve("com/eyecare/analytics/PostHogBuildConfig.kt")
        file.parentFile.mkdirs()
        file.writeText(
            """
            package com.eyecare.analytics

            internal object PostHogBuildConfig {
                const val PROJECT_TOKEN = "$token"
                const val HOST = "$host"
            }
            """.trimIndent() + "\n",
        )
    }
}

kotlin {
    jvmToolchain(21)
    jvm("desktop")

    sourceSets {
        val desktopMain by getting
        desktopMain.kotlin.srcDir(generatePostHogConfig)
        val desktopTest by getting

        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.material3)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.room.runtime)
            implementation(libs.sqlite.bundled)
            implementation(libs.posthog.kmp)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        desktopMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)
            implementation(project.dependencies.platform(libs.opentelemetry.bom))
            implementation(libs.opentelemetry.api)
            implementation(libs.opentelemetry.sdk)
            implementation(libs.opentelemetry.exporter.otlp)
        }
        desktopTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

dependencies {
    add("kspDesktop", libs.room.compiler)
}

room {
    schemaDirectory("$projectDir/schemas")
}

compose.resources {
    packageOfResClass = "com.eyecare.resources"
    publicResClass = false
}

compose.desktop {
    application {
        mainClass = "com.eyecare.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "DryEyes"
            packageVersion = "1.0.0"
            description = "Szemkímélő szünetek és szemtorna"
            vendor = "DryEyes"
            modules("java.sql", "jdk.unsupported")
            macOS { bundleID = "com.eyecare.dryeyes" }
            windows { menuGroup = "DryEyes"; upgradeUuid = "8f3c2a5e-6b1d-4f7e-9a2c-3d4e5f6a7b8c" }
            linux { packageName = "dryeyes" }
        }
    }
}
