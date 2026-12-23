package com.eyecare

import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.application
import com.eyecare.analytics.PostHogAnalyticsTracker
import com.eyecare.analytics.PostHogLogs
import com.eyecare.analytics.initPostHog
import com.eyecare.database.DatabaseFactory
import com.eyecare.di.AppContainer
import com.eyecare.presentation.ExerciseRun
import com.eyecare.presentation.Fmt
import com.eyecare.presentation.Tab
import com.eyecare.presentation.exercise.ExerciseSessionViewModel.State
import com.eyecare.presentation.floating.ExerciseContent
import com.eyecare.presentation.floating.SuccessContent
import com.eyecare.presentation.floating.ToastContent
import com.eyecare.presentation.panel.OnboardingContent
import com.eyecare.presentation.panel.PanelContent
import com.eyecare.presentation.ui.EC
import com.eyecare.platform.window.CornerWindow
import com.eyecare.platform.window.usableBounds
import com.eyecare.resources.Res
import com.eyecare.resources.app_icon
import com.eyecare.resources.tray_icon
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import org.jetbrains.compose.resources.painterResource

private const val PANEL_WIDTH = 440
private const val PANEL_MAX_HEIGHT = 790

fun main() {
    initPostHog()
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)
    val container = AppContainer(DatabaseFactory.create(), appScope, analytics = PostHogAnalyticsTracker)
    val alreadySetUp = runBlocking {
        container.initialize()
        container.settingsRepository.getSettings().setupAt != null
    }
    // Starting the app is an explicit action: show the panel so it's clear it runs (in the tray).
    PostHogLogs.info("app_started", "already_set_up" to alreadySetUp.toString())
    if (alreadySetUp) container.ui.openPanel(Tab.HOME)

    application {
        val ui by container.ui.state.collectAsState()
        val settings by container.settingsRepository.observeSettings().collectAsState(null)
        val sched by container.scheduler.state.collectAsState()
        val appIcon = painterResource(Res.drawable.app_icon)
        val panelFocus = remember { PanelFocus() }

        // The scheduler lives as long as the application, also while only the tray icon is shown.
        LaunchedEffect(Unit) { container.scheduler.run() }

        val setUp = settings?.setupAt != null
        val nextText = when {
            !setUp -> "—"
            sched.dueNow -> "most"
            else -> sched.next?.let { Fmt.dayPrefixed(it.at, container.clock.now(), container.clock.zone(), omitToday = true) } ?: "—"
        }

        Tray(
            icon = painterResource(Res.drawable.tray_icon),
            tooltip = "EyeCare",
            onAction = {
                // A covered or minimised panel comes to the front; only the one in use is closed.
                if (setUp) { if (panelFocus.inUse()) container.ui.togglePanel() else container.ui.showPanel() }
            },
            menu = {
                Item("EyeCare · következő szünet: $nextText", enabled = false, onClick = {})
                Separator()
                Item("Vezérlőpult megnyitása", enabled = setUp, onClick = { container.ui.showPanel() })
                Item("Gyakorlat indítása most", enabled = setUp, onClick = { container.ui.startExercise() })
                Item("Heti rutin", enabled = setUp, onClick = { container.ui.showPanel(Tab.SCHEDULE) })
                Separator()
                Item("Kilépés az EyeCare-ből", onClick = {
                    PostHogLogs.info("app_quit_requested")
                    container.ui.quit(::exitApplication)
                })
            },
        )

        val panelHeight = minOf(PANEL_MAX_HEIGHT, usableBounds().height - 20).dp

        if (settings != null && !setUp) {
            CornerWindow(
                title = "EyeCare – Első indítás", width = PANEL_WIDTH.dp, height = panelHeight, icon = appIcon,
                alwaysOnTop = false, onCloseRequest = {},
            ) {
                OnboardingContent(container, ui, onMinimize = { window.isMinimized = true })
            }
        }

        // Always composed (hidden when closed): a tray icon alone does not keep a Compose app alive.
        CornerWindow(
            title = "EyeCare", width = PANEL_WIDTH.dp, height = panelHeight, icon = appIcon,
            // An ordinary window: clicking elsewhere may cover it, but never closes it.
            alwaysOnTop = false,
            visible = setUp && ui.panelOpen,
            onCloseRequest = { container.ui.closePanel() },
            onFocusChange = { panelFocus.changed(it) },
        ) {
            LaunchedEffect(Unit) {
                window.rootPane.registerKeyboardAction(
                    { container.ui.closePanel() },
                    javax.swing.KeyStroke.getKeyStroke("ESCAPE"),
                    javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW,
                )
            }
            val open = setUp && ui.panelOpen
            LaunchedEffect(open, ui.panelRaise) {
                if (open) {
                    window.isMinimized = false
                    window.toFront()
                    window.requestFocus()
                }
            }
            // Recreated on every opening: fresh tab state and the next banner in rotation.
            if (open) PanelContent(container, ui, onMinimize = { window.isMinimized = true })
        }

        ui.exercise?.let { run -> key(run.run) { ExerciseWindow(container, run, appIcon) } }

        ui.success?.let { feedback ->
            CornerWindow(
                title = "Szép munka!", width = 400.dp, height = null, icon = appIcon, alwaysOnTop = true,
                onCloseRequest = { container.ui.closeSuccess() },
            ) {
                SuccessContent(feedback, onClose = { container.ui.closeSuccess() })
            }
        }

        val toast = ui.toast
        if (toast != null && ui.exercise == null && ui.success == null) {
            key(toast.reminderId, toast.isSnoozeRepeat) {
                val shownAt = remember { Fmt.hm(container.clock.now(), container.clock.zone()) }
                CornerWindow(
                    title = "EyeCare", width = 364.dp, height = null, icon = appIcon, alwaysOnTop = true, focusable = false,
                    radius = 8.dp, background = EC.toastBg, border = EC.toastBorder,
                    onCloseRequest = { container.ui.toastClose() },
                ) {
                    ToastContent(
                        event = toast,
                        nowText = shownAt,
                        snoozeMinutes = settings?.snoozeMinutes ?: 10,
                        zone = container.clock.zone(),
                        onStart = { container.ui.toastStart() },
                        onSnooze = { container.ui.toastSnooze() },
                        onClose = { container.ui.toastClose() },
                    )
                }
            }
        }
    }
}

@Composable
private fun ApplicationScope.ExerciseWindow(container: AppContainer, run: ExerciseRun, icon: androidx.compose.ui.graphics.painter.Painter) {
    val scope = rememberCoroutineScope()
    val vm = remember { container.exerciseSession(scope, run.reminderId).also { it.start() } }
    val state by vm.state.collectAsState()
    LaunchedEffect(state) {
        when (val s = state) {
            is State.Finished -> container.ui.exerciseFinished(s.feedback)
            is State.Aborted, is State.Unavailable -> container.ui.exerciseAborted(run.reminderId)
            else -> Unit
        }
    }
    CornerWindow(
        title = "Szemtorna", width = 400.dp, height = null, icon = icon, alwaysOnTop = true,
        onCloseRequest = { vm.abort() },
    ) {
        ExerciseContent(vm, onAbort = { vm.abort() }, dragArea = { content -> WindowDraggableArea { content() } })
    }
}

/**
 * Clicking the tray icon takes the focus away from the panel first, so a panel that lost it only a
 * moment ago still counts as the window in use.
 */
private class PanelFocus {
    private var focused = false
    private var lostAt = 0L
    fun changed(nowFocused: Boolean) {
        if (focused && !nowFocused) lostAt = System.currentTimeMillis()
        focused = nowFocused
    }
    fun inUse() = focused || System.currentTimeMillis() - lostAt < 400
}
