package eu.teele.neugesplitter.work

import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class MorningsTest {

    private val context = RuntimeEnvironment.getApplication()

    @Before
    fun initialise() {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
    }

    private fun scheduled() =
        WorkManager.getInstance(context).getWorkInfosForUniqueWork(Mornings.NAME).get()

    private fun at(time: String) =
        ZonedDateTime.of(
            LocalDate.parse("2026-10-07"),
            LocalTime.parse(time),
            ZoneId.of("Europe/Berlin"),
        )

    @Test
    fun `the next morning is at eight, today if before it, else tomorrow (RE-12)`() {
        assertEquals(Duration.ofMinutes(90), untilMorning(at("06:30")))
        assertEquals(Duration.ofHours(24), untilMorning(at("08:00")))
        assertEquals(Duration.ofHours(12), untilMorning(at("20:00")))
    }

    @Test
    fun `the morning's check is scheduled once, and each schedules the next (RE-12)`() {
        val mornings = Mornings(context)
        mornings.schedule()
        val first = scheduled().single()
        assertEquals(WorkInfo.State.ENQUEUED, first.state)
        mornings.schedule()
        assertEquals(first.id, scheduled().single().id)

        val worker = TestListenableWorkerBuilder<MorningWorker>(context).build()
        assertEquals(ListenableWorker.Result.success(), runBlocking { worker.doWork() })
        assertEquals(2, scheduled().size)
    }
}
