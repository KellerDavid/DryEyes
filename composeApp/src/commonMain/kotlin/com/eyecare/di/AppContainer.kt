package com.eyecare.di

import com.eyecare.core.advertisement.AdManager
import com.eyecare.core.analytics.AnalyticsTracker
import com.eyecare.core.analytics.NoOpAnalyticsTracker
import com.eyecare.core.scheduler.ReminderScheduler
import com.eyecare.data.database.AppDatabase
import com.eyecare.data.datasource.DefaultData
import com.eyecare.data.repository.RoomExerciseRepository
import com.eyecare.data.repository.RoomReminderRepository
import com.eyecare.data.repository.RoomScheduleRepository
import com.eyecare.data.repository.RoomSettingsRepository
import com.eyecare.domain.time.AppClock
import com.eyecare.domain.time.SystemAppClock
import java.time.LocalDate
import com.eyecare.domain.usecase.AbortExerciseUseCase
import com.eyecare.domain.usecase.CompleteExerciseUseCase
import com.eyecare.domain.usecase.DeleteBandUseCase
import com.eyecare.domain.usecase.DismissReminderUseCase
import com.eyecare.domain.usecase.QuitAppUseCase
import com.eyecare.domain.usecase.SaveBandUseCase
import com.eyecare.domain.usecase.SnoozeReminderUseCase
import com.eyecare.domain.usecase.StartFromReminderUseCase
import com.eyecare.presentation.UiController
import com.eyecare.presentation.exercise.ExerciseSessionViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

/** Manual dependency wiring (no DI framework needed at MVP size). */
class AppContainer(
    database: AppDatabase,
    appScope: CoroutineScope,
    val clock: AppClock = SystemAppClock,
    val analytics: AnalyticsTracker = NoOpAnalyticsTracker,
) {
    val scheduleRepository = RoomScheduleRepository(database)
    val reminderRepository = RoomReminderRepository(database)
    val exerciseRepository = RoomExerciseRepository(database)
    val settingsRepository = RoomSettingsRepository(database)

    /** UI state holder; also the NotificationManager the scheduler talks to. */
    val ui = UiController(this, appScope)
    val scheduler = ReminderScheduler(scheduleRepository, reminderRepository, ui, clock, analytics)
    val adManager = AdManager()

    val saveBand = SaveBandUseCase(scheduleRepository, reminderRepository, settingsRepository, scheduler, clock, analytics)
    val deleteBand = DeleteBandUseCase(scheduleRepository, reminderRepository, scheduler, clock)
    val snoozeReminder = SnoozeReminderUseCase(reminderRepository, settingsRepository, ui, scheduler, clock, analytics)
    val dismissReminder = DismissReminderUseCase(reminderRepository, ui, scheduler, analytics)
    val startFromReminder = StartFromReminderUseCase(reminderRepository, scheduler)
    val abortExercise = AbortExerciseUseCase(reminderRepository, scheduler)
    val completeExercise = CompleteExerciseUseCase(exerciseRepository, reminderRepository, scheduleRepository, scheduler, clock, analytics)
    val quitApp = QuitAppUseCase(reminderRepository)

    init {
        appScope.launch {
            while (true) {
                kotlinx.coroutines.delay((60 * 60 * 1000L).milliseconds) // every hour
                try {
                    checkAndSendDailySummary()
                } catch (_: Exception) {
                    // ignore
                }
            }
        }
    }

    suspend fun recordBannerClick(banner: com.eyecare.core.advertisement.AdBanner) {
        val settings = settingsRepository.getSettings()
        val updated = when (banner) {
            com.eyecare.core.advertisement.AdBanner.AQUALID -> settings.copy(bannerClicksAquaLid = settings.bannerClicksAquaLid + 1)
            com.eyecare.core.advertisement.AdBanner.BLUESHIELD -> settings.copy(bannerClicksBlueShield = settings.bannerClicksBlueShield + 1)
            com.eyecare.core.advertisement.AdBanner.ERGOSTAND -> settings.copy(bannerClicksErgoStand = settings.bannerClicksErgoStand + 1)
        }
        settingsRepository.saveSettings(updated)
    }

    suspend fun checkAndSendDailySummary() {
        if (!com.eyecare.core.analytics.AnalyticsConfig.isSummaryEnabled) return
        val now = clock.now()
        val zone = clock.zone()
        val todayDate = now.atZone(zone).toLocalDate()
        val todayStr = todayDate.toString()
        val settings = settingsRepository.getSettings()

        val lastLaunch = settings.lastLaunchDate
        val updatedLaunches = if (lastLaunch == todayStr) settings.appLaunchesTodayCount + 1 else 1
        val updatedSettings = settings.copy(
            appLaunchesTodayCount = updatedLaunches,
            lastLaunchDate = todayStr,
        )
        settingsRepository.saveSettings(updatedSettings)

        val lastSentStr = settings.lastSummarySentDate
        val startDate = if (lastSentStr != null) {
            try {
                LocalDate.parse(lastSentStr).plusDays(1)
            } catch (_: Exception) {
                todayDate.minusDays(7)
            }
        } else {
            todayDate
        }

        val effectiveStartDate = maxOf(startDate, todayDate.minusDays(7))

        var targetDate = effectiveStartDate
        while (!targetDate.isAfter(todayDate)) {
            val dateStr = targetDate.toString()
            if (settingsRepository.getSettings().lastSummarySentDate == dateStr && dateStr != todayStr) {
                targetDate = targetDate.plusDays(1)
                continue
            }

            val bands = scheduleRepository.getBands()
            val instances = com.eyecare.core.scheduler.NextTriggerCalculator.instances(bands, targetDate, targetDate, zone)
            val scheduledRoutines = instances.flatMap { it.slots }.size
            val dayStart = targetDate.atStartOfDay(zone).toInstant()
            val dayEnd = targetDate.plusDays(1).atStartOfDay(zone).toInstant()
            val completions = exerciseRepository.getCompletionsSince(dayStart)
            val completedRoutines = completions.count { !it.completedAt.isBefore(dayStart) && it.completedAt.isBefore(dayEnd) }
            val completionRate = if (scheduledRoutines == 0) 1f else (completedRoutines.toFloat() / scheduledRoutines).coerceAtMost(1f)
            val activeDaysCount = bands.sumOf { it.days.size }

            val appLaunchesForDay = if (dateStr == todayStr) updatedLaunches else 1
            val currentSettings = settingsRepository.getSettings()

            analytics.track(
                com.eyecare.core.analytics.AnalyticsEvent.DailyEngagementSummary(
                    date = dateStr,
                    completedRoutines = completedRoutines,
                    scheduledRoutines = scheduledRoutines,
                    completionRate = completionRate,
                    activeDaysCount = activeDaysCount,
                    bannerClicksAquaLid = currentSettings.bannerClicksAquaLid,
                    bannerClicksBlueShield = currentSettings.bannerClicksBlueShield,
                    bannerClicksErgoStand = currentSettings.bannerClicksErgoStand,
                    appLaunchesToday = appLaunchesForDay,
                ),
            )

            settingsRepository.saveSettings(settingsRepository.getSettings().copy(lastSummarySentDate = dateStr))
            targetDate = targetDate.plusDays(1)
        }
    }

    fun exerciseSession(scope: CoroutineScope, reminderId: Long?) =
        ExerciseSessionViewModel(scope, exerciseRepository, completeExercise, analytics, reminderId)

    /** First-launch data and recovery of reminders left open by a previous run. */
    suspend fun initialize() {
        DefaultData.seedIfEmpty(exerciseRepository)
        scheduler.recoverAfterRestart()
        checkAndSendDailySummary()
    }
}
