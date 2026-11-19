package eu.teele.neugesplitter.sync.writer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class DebounceTest {

    private var runs = 0
    private var quiet = 2.seconds

    private fun TestScope.debounce() = Debounce(backgroundScope, { quiet }) { runs++ }

    @Test
    fun `a burst is written once, after it stops (SY-14)`() = runTest {
        val debounce = debounce()
        debounce.changed()
        advanceTimeBy(1.seconds)
        debounce.changed()
        advanceTimeBy(1900.milliseconds)
        assertEquals(0, runs)
        advanceTimeBy(200.milliseconds)
        assertEquals(1, runs)
        advanceTimeBy(10.seconds)
        assertEquals(1, runs)
    }

    @Test
    fun `a steady trickle keeps holding the write back, however long (TR-14)`() = runTest {
        val debounce = debounce()
        repeat(20) {
            debounce.changed()
            advanceTimeBy(1500.milliseconds)
        }
        assertEquals(0, runs)
        advanceTimeBy(600.milliseconds)
        assertEquals(1, runs)
    }

    @Test
    fun `a changed delay counts from the next change on, and none writes at once (SY-14)`() =
        runTest {
            val debounce = debounce()
            quiet = 1.minutes
            debounce.changed()
            advanceTimeBy(59.seconds)
            assertEquals(0, runs)
            quiet = Duration.ZERO
            debounce.changed()
            debounce.changed()
            runCurrent()
            assertEquals(1, runs)
            advanceTimeBy(1.minutes)
            assertEquals(1, runs)
        }

    @Test
    fun `a manual sync does not wait (SY-9)`() = runTest {
        val debounce = debounce()
        debounce.changed()
        advanceTimeBy(1.seconds)
        debounce.now()
        runCurrent()
        assertEquals(1, runs)
        debounce.now()
        runCurrent()
        assertEquals(2, runs)
    }

    @Test
    fun `a change during a run waits for the next one`() = runTest {
        val debounce = debounce()
        debounce.now()
        debounce.changed()
        runCurrent()
        assertEquals(1, runs)
        advanceTimeBy(2100.milliseconds)
        assertEquals(2, runs)
    }
}
