package com.eyecare.core.scheduler

import com.eyecare.domain.model.TimeBand
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

/** Why a band cannot be saved or deleted. */
sealed interface BandProblem {
    data object NoDays : BandProblem
    data object InvalidTime : BandProblem
    data object InvalidInterval : BandProblem
    data class Overlap(val other: TimeBand) : BandProblem

    /** The band is running right now: only its end may be moved earlier (but not into the past). */
    data object Running : BandProblem
}

/** Rules for editing the weekly routine; enforced by the use cases, shown live by the editor. */
object BandRules {
    private const val MINUTES_PER_WEEK = 7 * TimeBand.MINUTES_PER_DAY

    /** Problems of the band itself, regardless of the rest of the routine. */
    fun fieldProblem(band: TimeBand): BandProblem? {
        val minutesOfDay = 0 until TimeBand.MINUTES_PER_DAY
        return when {
            band.days.isEmpty() -> BandProblem.NoDays
            band.startMinute !in minutesOfDay || band.endMinute !in minutesOfDay -> BandProblem.InvalidTime
            band.intervalMinutes !in TimeBand.INTERVAL_RANGE -> BandProblem.InvalidInterval
            else -> null
        }
    }

    /** Null when [candidate] may be saved next to [existing] (which may contain its stored version). */
    fun saveProblem(candidate: TimeBand, existing: List<TimeBand>, now: Instant, zone: ZoneId): BandProblem? {
        fieldProblem(candidate)?.let { return it }
        val stored = existing.firstOrNull { it.id == candidate.id }
        val running = stored?.let { runningInstance(it, now, zone) }
        if (stored != null && running != null) {
            // Shortening cannot create an overlap, so that needs no check here.
            val onlyEndChanged = candidate.copy(endMinute = stored.endMinute) == stored
            val notLonger = candidate.durationMinutes <= stored.durationMinutes
            val newEnd = running.start.atZone(zone).toLocalDateTime()
                .plusMinutes(candidate.durationMinutes.toLong()).atZone(zone).toInstant()
            return if (onlyEndChanged && notLonger && newEnd.isAfter(now)) null else BandProblem.Running
        }
        return existing.firstOrNull { it.id != candidate.id && overlaps(it, candidate) }?.let { BandProblem.Overlap(it) }
    }

    fun deleteProblem(id: Long, existing: List<TimeBand>, now: Instant, zone: ZoneId): BandProblem? =
        BandProblem.Running.takeIf { existing.any { it.id == id && isRunning(it, now, zone) } }

    fun isRunning(band: TimeBand, now: Instant, zone: ZoneId): Boolean = runningInstance(band, now, zone) != null

    /** Whether the bands share any minute of the week; touching ends are fine. Inactive bands count too. */
    fun overlaps(a: TimeBand, b: TimeBand): Boolean = a.days.any { dayA ->
        b.days.any { dayB ->
            val startA = weekMinute(dayA, a)
            val startB = weekMinute(dayB, b)
            // Shifting by a week covers bands that run over from Sunday to Monday.
            listOf(-MINUTES_PER_WEEK, 0, MINUTES_PER_WEEK).any { shift ->
                startA < startB + shift + b.durationMinutes && startB + shift < startA + a.durationMinutes
            }
        }
    }

    private fun weekMinute(day: DayOfWeek, band: TimeBand) = (day.value - 1) * TimeBand.MINUTES_PER_DAY + band.startMinute

    private fun runningInstance(band: TimeBand, now: Instant, zone: ZoneId): BandInstance? {
        val today = now.atZone(zone).toLocalDate()
        return NextTriggerCalculator.instances(listOf(band), today.minusDays(1), today, zone).firstOrNull { now in it }
    }
}
