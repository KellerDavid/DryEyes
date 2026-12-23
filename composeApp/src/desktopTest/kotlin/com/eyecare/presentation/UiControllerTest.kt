package com.eyecare.presentation

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.eyecare.data.database.AppDatabase
import com.eyecare.di.AppContainer
import com.eyecare.testing.FakeClock
import com.eyecare.testing.band
import com.eyecare.testing.local
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class UiControllerTest {
    private val db = Room.inMemoryDatabaseBuilder<AppDatabase>().setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
    private val scope = CoroutineScope(Job() + Dispatchers.Default)
    private val container = AppContainer(db, scope, FakeClock(local("2026-11-23T08:00")))
    private val ui = container.ui

    @AfterTest
    fun close() = db.close()

    private suspend fun settle() = withTimeout(10_000) { scope.coroutineContext.job.children.toList().joinAll() }

    @Test
    fun `an edit in progress survives raising the panel and an exercise, but not closing`() {
        ui.openPanel(Tab.SCHEDULE)
        ui.newBand()
        ui.showPanel()
        ui.showPanel(Tab.SCHEDULE)
        assertNotNull(ui.state.value.draft)

        ui.startExercise(null)
        assertFalse(ui.state.value.panelOpen)
        ui.showPanel()
        assertEquals(Tab.SCHEDULE, ui.state.value.tab)
        assertNotNull(ui.state.value.draft)

        ui.closePanel()
        ui.showPanel()
        assertEquals(Tab.HOME, ui.state.value.tab)
        assertNull(ui.state.value.draft)
    }

    @Test
    fun `refused save keeps the editor open, a valid one closes it`() = runBlocking<Unit> {
        container.saveBand(band(id = 0))
        ui.openPanel(Tab.SCHEDULE)
        ui.newBand() // default band: same hours as the stored one
        ui.saveDraft()
        settle()
        assertNotNull(ui.state.value.draft)
        assertEquals(1, container.scheduleRepository.getBands().size)

        ui.updateDraft { it.copy(startMinute = 17 * 60, endMinute = 18 * 60 + 5) }
        ui.saveDraft()
        settle()
        assertNull(ui.state.value.draft)
        assertEquals(2, container.scheduleRepository.observeBands().first().size)
    }
}
