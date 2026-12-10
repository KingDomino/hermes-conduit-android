package app.conduit.android.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Pinned scheduled jobs, after iOS `V2ScheduledList`'s AppStorage pins (V2TasksView.swift:205-236). */
class CronPinsTest {

    private fun job(id: String, name: String = id) = CronJob(id = id, name = name)

    @Test
    fun `a key is the profile and the job id`() {
        assertEquals("work\tj1", CronPinLogic.pinKey("work", "j1"))
    }

    @Test
    fun `pins are one line each and read back in order`() {
        val keys = listOf("work\tb", "default\ta")
        assertEquals("work\tb\ndefault\ta", CronPinLogic.encode(keys))
        assertEquals(keys, CronPinLogic.decode(CronPinLogic.encode(keys)))
        assertEquals(listOf("work\tb"), CronPinLogic.decode("work\tb\n\n"))
        assertEquals(emptyList<String>(), CronPinLogic.decode(null))
    }

    @Test
    fun `a toggle pins then unpins`() {
        val key = CronPinLogic.pinKey("default", "j1")
        val pinned = CronPinLogic.toggle(emptyList(), key)
        assertEquals(listOf(key), pinned)
        assertEquals(emptyList<String>(), CronPinLogic.toggle(pinned, key))
    }

    @Test
    fun `pinned jobs come first in pin order, the rest after`() {
        val jobs = listOf(job("a"), job("b"), job("c"))
        val keys = listOf(CronPinLogic.pinKey("default", "c"), CronPinLogic.pinKey("default", "a"))
        val (pinned, others) = CronPinLogic.split(jobs, keys, "default")
        assertEquals(listOf("c", "a"), pinned.map { it.id })
        assertEquals(listOf("b"), others.map { it.id })
    }

    @Test
    fun `another profile's pin and a deleted job are left out`() {
        val jobs = listOf(job("a"), job("b"))
        val keys = listOf(
            CronPinLogic.pinKey("work", "a"),
            CronPinLogic.pinKey("default", "gone"),
            CronPinLogic.pinKey("default", "b"),
            CronPinLogic.pinKey("default", "b"),
        )
        val (pinned, others) = CronPinLogic.split(jobs, keys, "default")
        assertEquals(listOf("b"), pinned.map { it.id })
        assertEquals(listOf("a"), others.map { it.id })
    }
}
