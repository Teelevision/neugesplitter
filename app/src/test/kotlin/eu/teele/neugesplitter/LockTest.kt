package eu.teele.neugesplitter

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LockTest {

    private var now = 0L
    private var enabled = true
    private val owner =
        object : LifecycleOwner {
            override val lifecycle: Lifecycle
                get() = error("not used")
        }

    private fun lock() = Lock({ enabled }, { now })

    private fun Lock.away(millis: Long) {
        onStop(owner)
        now += millis
        onStart(owner)
    }

    @Test
    fun `the app starts locked while the lock is on, and unlocked while it is off (PR-13)`() {
        assertTrue(lock().locked)
        enabled = false
        assertFalse(lock().locked)
    }

    @Test
    fun `the app locks again only after a minute away (PR-13)`() {
        val lock = lock()
        lock.onStart(owner)
        lock.unlock()

        lock.away(AWAY.inWholeMilliseconds - 1)
        assertFalse(lock.locked)

        lock.away(AWAY.inWholeMilliseconds)
        assertTrue(lock.locked)
    }

    @Test
    fun `going from one of the app's activities to another is not being away (PR-13)`() {
        val lock = lock()
        lock.onStart(owner)
        lock.unlock()

        lock.onStart(owner)
        now += AWAY.inWholeMilliseconds * 5
        lock.onStop(owner)
        lock.onStart(owner)
        assertFalse(lock.locked)
    }

    @Test
    fun `with the lock switched off, being away does not lock (PR-13)`() {
        val lock = lock()
        lock.onStart(owner)
        lock.unlock()
        enabled = false

        lock.away(AWAY.inWholeMilliseconds * 10)
        assertFalse(lock.locked)
    }
}
