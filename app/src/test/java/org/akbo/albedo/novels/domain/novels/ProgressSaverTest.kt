package org.akbo.albedo.novels.domain.novels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressSaverTest {
    private var now = 1_000_000L
    private val sent = mutableListOf<ProgressSave>()

    /** Scheduled actions with their due time; [advance] runs the due ones. */
    private val timers = mutableListOf<Pair<Long, () -> Unit>>()

    private val scheduler =
        SaveScheduler { delay, action ->
            val entry = (now + delay) to action
            timers += entry
            Cancellable { timers.remove(entry) }
        }

    private val saver = ProgressSaver({ sent += it }, scheduler, { now })

    private fun advance(millis: Long) {
        now += millis
        timers.filter { it.first <= now }.forEach { entry ->
            timers.remove(entry)
            entry.second()
        }
    }

    private fun save(
        chapterId: String,
        position: Double?,
    ) = ProgressSave("n1", chapterId, position)

    @Test
    fun `opening a chapter saves it at the top`() {
        saver.open("n1", "c1")

        assertEquals(listOf(save("c1", 0.0)), sent)
    }

    @Test
    fun `restoring the saved chapter sends nothing until the reader scrolls elsewhere`() {
        saver.open("n1", "c2", position = 0.6, save = false)
        saver.scrolled(0.6)
        advance(60_000)

        assertTrue(sent.isEmpty())

        saver.scrolled(0.7)
        advance(0)
        assertEquals(listOf(save("c2", 0.7)), sent)
    }

    @Test
    fun `scrolling saves at most every 15 seconds with the latest position`() {
        saver.open("n1", "c1")
        saver.scrolled(0.1)
        saver.scrolled(0.2)
        advance(14_999)
        assertEquals(1, sent.size)

        advance(1)
        assertEquals(save("c1", 0.2), sent.last())

        saver.scrolled(0.3)
        advance(10_000)
        assertEquals(2, sent.size)
        advance(5_000)
        assertEquals(listOf(save("c1", 0.0), save("c1", 0.2), save("c1", 0.3)), sent)
    }

    @Test
    fun `scrolling back to the saved position does not send`() {
        saver.open("n1", "c1")
        saver.scrolled(0.4)
        saver.scrolled(0.0)
        advance(20_000)

        assertEquals(listOf(save("c1", 0.0)), sent)
    }

    @Test
    fun `moving to another chapter sends the pending position first`() {
        saver.open("n1", "c1")
        saver.scrolled(0.8)
        saver.open("n1", "c2")
        advance(20_000)

        assertEquals(listOf(save("c1", 0.0), save("c1", 0.8), save("c2", 0.0)), sent)
    }

    @Test
    fun `flush sends only unsent positions, for example when the app goes to the background`() {
        saver.open("n1", "c1")
        saver.flush()
        saver.scrolled(0.5)
        saver.flush()
        saver.flush()

        assertEquals(listOf(save("c1", 0.0), save("c1", 0.5)), sent)
        assertTrue("the timer is cancelled", timers.isEmpty())
    }

    @Test
    fun `after close nothing is saved`() {
        saver.open("n1", "c1")
        saver.scrolled(0.5)
        saver.close()
        saver.scrolled(0.9)
        saver.flush()
        advance(60_000)

        assertEquals(listOf(save("c1", 0.0)), sent)
    }

    @Test
    fun `unknown progress opens without saving`() {
        saver.open("n1", "c1", position = null, save = false)
        saver.flush()

        assertTrue(sent.isEmpty())
    }

    @Test
    fun `positions are clamped and rounded to four decimals`() {
        assertEquals(0.1235, ProgressSaver.roundPosition(0.123456), 0.0)
        assertEquals(1.0, ProgressSaver.roundPosition(1.7), 0.0)
        assertEquals(0.0, ProgressSaver.roundPosition(-0.2), 0.0)
        assertEquals(0.0, ProgressSaver.roundPosition(Double.NaN), 0.0)
    }
}
