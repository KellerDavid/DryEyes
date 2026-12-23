package com.eyecare.core.scheduler

import com.eyecare.core.analytics.NoOpAnalyticsTracker
import com.eyecare.domain.model.TimeBand
import com.eyecare.domain.usecase.DeleteBandUseCase
import com.eyecare.domain.usecase.SaveBandUseCase
import com.eyecare.testing.BUDAPEST
import com.eyecare.testing.FakeClock
import com.eyecare.testing.FakeReminderRepository
import com.eyecare.testing.FakeScheduleRepository
import com.eyecare.testing.FakeSettingsRepository
import com.eyecare.testing.RecordingNotifier
import com.eyecare.testing.band
import com.eyecare.testing.local
import kotlinx.coroutines.test.runTest
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.TUESDAY
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BandRulesTest {

    // 2026-11-23 is a Monday.
    private val stored = band() // weekdays 09:00–17:00

    private fun save(candidate: TimeBand, now: String, vararg existing: TimeBand = arrayOf(stored)) =
        BandRules.saveProblem(candidate, existing.toList(), local(now), BUDAPEST)

    @Test
    fun `overlapping bands are refused, touching ones are fine`() {
        val before = "2026-11-23T08:00"
        assertEquals(BandProblem.Overlap(stored), save(band(id = 0, start = "16:59", end = "18:00"), before))
        assertEquals(BandProblem.Overlap(stored), save(band(id = 0, start = "10:00", end = "11:00"), before))
        assertNull(save(band(id = 0, start = "17:00", end = "18:00"), before))
        assertNull(save(band(id = 0, start = "08:00", end = "09:00"), before))
        assertNull(save(band(id = 0, days = setOf(SUNDAY)), before))
    }

    @Test
    fun `inactive bands count as overlap and a band does not collide with itself`() {
        val off = band(active = false)
        assertEquals(BandProblem.Overlap(off), save(band(id = 0), "2026-11-23T08:00", off))
        assertNull(save(band(start = "10:00"), "2026-11-23T08:00"))
    }

    @Test
    fun `overlap across midnight and across the week boundary`() {
        val sundayNight = band(id = 2, days = setOf(SUNDAY), start = "22:00", end = "02:00")
        assertTrue(BandRules.overlaps(sundayNight, band(days = setOf(MONDAY), start = "01:00", end = "03:00")))
        assertTrue(BandRules.overlaps(band(days = setOf(MONDAY), start = "01:00", end = "03:00"), sundayNight))
        assertFalse(BandRules.overlaps(sundayNight, band(days = setOf(MONDAY), start = "02:00", end = "03:00")))
        assertFalse(BandRules.overlaps(sundayNight, band(days = setOf(TUESDAY), start = "01:00", end = "03:00")))
    }

    @Test
    fun `invalid fields are refused`() {
        val now = "2026-11-23T08:00"
        assertEquals(BandProblem.NoDays, save(band(days = emptySet()), now))
        assertEquals(BandProblem.InvalidTime, save(stored.copy(endMinute = TimeBand.INVALID_MINUTE), now))
        assertEquals(BandProblem.InvalidInterval, save(band(interval = 0), now))
        assertEquals(BandProblem.InvalidInterval, save(band(interval = 1441), now))
        assertNull(save(band(start = "09:07", interval = 1), now))
    }

    @Test
    fun `only the end of a running band can change, earlier but after now`() {
        val now = "2026-11-23T10:15:30"
        assertNull(save(band(end = "10:16"), now))
        assertNull(save(stored, now))
        assertEquals(BandProblem.Running, save(band(end = "10:15"), now))
        assertEquals(BandProblem.Running, save(band(end = "17:01"), now))
        assertEquals(BandProblem.Running, save(band(end = "09:00"), now)) // would mean a full day
        assertEquals(BandProblem.Running, save(band(start = "09:30"), now))
        assertEquals(BandProblem.Running, save(band(interval = 60), now))
        assertEquals(BandProblem.Running, save(band(active = false), now))
        assertNull(save(band(start = "09:30", interval = 60), "2026-11-23T17:00"))
    }

    @Test
    fun `running band that started yesterday can be shortened`() {
        val night = band(days = setOf(MONDAY), start = "22:00", end = "02:00")
        assertNull(save(night.copy(endMinute = 61), "2026-11-24T01:00", night))
        assertEquals(BandProblem.Running, save(night.copy(endMinute = 23 * 60), "2026-11-24T01:00", night))
    }

    @Test
    fun `use cases enforce the rules`() = runTest {
        val clock = FakeClock(local("2026-11-23T10:15"))
        val schedules = FakeScheduleRepository(listOf(stored))
        val reminders = FakeReminderRepository()
        val scheduler = ReminderScheduler(schedules, reminders, RecordingNotifier(), clock, NoOpAnalyticsTracker)
        val save = SaveBandUseCase(schedules, reminders, FakeSettingsRepository(), scheduler, clock, NoOpAnalyticsTracker)
        val delete = DeleteBandUseCase(schedules, reminders, scheduler, clock)

        assertEquals(BandProblem.Overlap(stored), save(band(id = 0, start = "16:00", end = "18:00")))
        assertEquals(BandProblem.Running, delete(stored.id))
        assertEquals(listOf(stored), schedules.getBands())

        assertNull(save(band(end = "10:16")))
        clock.set("2026-11-23T10:16")
        assertNull(delete(stored.id))
        assertTrue(schedules.getBands().isEmpty())
    }
}
