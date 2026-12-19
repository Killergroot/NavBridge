package com.example.navbridge

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class InfoTailsTest {
    private val deck = TailDeck()
    private val frame = InfoContext(null, 0, 0)
    private val direct = Executor { it.run() }

    private fun fill(id: InfoId, vararg lines: String, enabled: Boolean = true, expiry: Long = 1000) {
        val fake = LineProvider(id, enabled) { lines.toList() }
        deck.prepare(fake, frame, direct) { deck.publish(id, TailBatch(it, expiry)) }
    }

    private fun send(time: Long = 0): Tail? {
        var result: Tail? = null
        assertTrue(deck.dispatch(time, false) { result = it; true })
        return result
    }

    @Test fun rotatesEnabledFreshProvidersAndSkipsExhaustedOnes() {
        fill(InfoId.VIBE, "A1", "A2", "A3")
        fill(InfoId.WEATHER, "B1", "B2")
        fill(InfoId.AIR, "C1", enabled = false)
        fill(InfoId.PLACES, "D1", "D2", expiry = 10)
        assertEquals(listOf("A1", "B1", "D1", "A2", "B2", "A3"),
            listOf(0L, 1, 2, 3, 4, 10).map { send(it)?.line })
        assertNull(send(11))
    }

    @Test fun alternativesNeverFollowTheSameProviderAndRecentLinesAreGlobal() {
        fill(InfoId.VIBE, "same", "vibe two")
        fill(InfoId.WEATHER, "same", "other")
        assertEquals(Tail(InfoId.VIBE, "same"), send())
        assertEquals(Tail(InfoId.WEATHER, "other"), send())
        assertEquals(Tail(InfoId.VIBE, "vibe two"), send())
    }

    @Test fun repeatedLinesNeedTwentyInterveningPostedCues() {
        fill(InfoId.AIR, "once")
        assertFalse(deck.dispatch(0, false) { false })
        assertEquals("once", send()?.line)
        repeat(20) { assertNull(send()) }
        assertEquals("once", send()?.line)
        assertFalse(deck.dispatch(0, true) { fail("No info-only notification without a line"); true })
    }

    @Test fun capAppliesBeforeDuplicateComparisonAndNeverSplitsSurrogatePairs() {
        val common = "x".repeat(26) + "🚲"
        fill(InfoId.VIBE, common + "a", common + "b", "line\nbreak")
        assertEquals("x".repeat(26) + "…", send()?.line)
        assertEquals("line break", send()?.line)
        assertNull(send())
    }

    @Test fun failedAndBlockedProvidersCannotDelayPostingATurn() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pool = Executors.newSingleThreadExecutor()
        try {
            val slow = LineProvider(InfoId.WEATHER, true) {
                entered.countDown()
                release.await()
                emptyList()
            }
            val failed = LineProvider(InfoId.ROAD, true) { error("offline") }
            deck.prepare(failed, frame, direct) { deck.publish(InfoId.ROAD, TailBatch(it, 1000)) }
            deck.prepare(slow, frame, pool) { }
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            // The provider stays blocked until after the real dispatch callback has sent the cue.
            assertNull(send())
            assertEquals(1L, release.count)
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }

    @Test fun localVibeHasSixtyDistinctShortNotesAndMeasuredStats() {
        val lines = Vibe.lines(frame)
        assertTrue(lines.distinct().size >= 61)
        assertTrue(lines.all { it.length <= 28 })
        val ride = RideStats(0, 5100.0, 0, 14.9)
        val stats = Vibe.lines(frame.copy(ride = ride, elapsed = 120_000))
        assertTrue(stats.containsAll(listOf("5 km milestone", "Ride time 2 min", "Pace 15 km/h", "Ridden 5.1 km")))
        assertFalse(Vibe.lines(frame.copy(ride = ride.copy(milestoneSent = 5))).contains("5 km milestone"))
    }

    @Test fun endingARideRemovesPreparedLinesAndRotationHistory() {
        fill(InfoId.VIBE, "first")
        send()
        deck.endRide()
        assertNull(deck.choose(0))
        fill(InfoId.VIBE, "first", "second")
        assertEquals("first", send()?.line)
    }

    @Test fun dueMilestoneGetsNextVibeSlotWithoutInterruptingRotation() {
        fill(InfoId.VIBE, "ordinary")
        send()
        deck.publish(InfoId.VIBE, TailBatch(listOf("ordinary", "another", "5 km milestone"), 100, "5 km milestone"))
        fill(InfoId.WEATHER, "Weather")
        assertEquals("Weather", send()?.line)
        assertEquals("5 km milestone", send()?.line)
        assertEquals("another", send()?.line)
    }

    @Test fun defaultsAndExportProtectRideData() {
        assertEquals("[coordinates] [API key]", Privacy.scrub("12.345678, -98.765432 secret123", "secret123"))
        assertEquals("url?[API key] [coordinate]", Privacy.scrub("url?key=secret123 lat=12.3", "secret123"))
        assertEquals("1,2 km", Privacy.scrub("1,2 km", ""))
        assertEquals("[coordinates]", Privacy.scrub("51.50 -0.12", ""))
    }
}
