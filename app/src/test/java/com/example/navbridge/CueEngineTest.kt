package com.example.navbridge

import org.junit.Assert.*
import org.junit.Test

// Synthetic, unverified inputs exercise cue behavior. The observed phone capture is in MapsCaptureTest.
class CueEngineTest {
    private val engine = CueEngine()
    private val sent = mutableListOf<Pair<Cue, String>>()

    private fun feed(fields: List<String>, time: Long, settings: CueSettings = CueSettings()) {
        engine.accept(NavigationParser.parse(fields), time, settings) { cue, reason -> sent.add(cue to reason) }
    }

    @Test fun replayProducesEveryArrowAndBothThresholds() {
        replaySamples.forEachIndexed { i, sample -> feed(sample, i * 5_000L) }
        assertEquals(listOf("←", "←", "←", "↗", "↖", "⟳", "↶", "↑", "↖", "↗", "↰", "↱", "→", "⚑"),
            sent.map { it.first.title.substringBefore(' ') })
        assertEquals(listOf("new instruction", "threshold 200 m", "threshold 50 m"),
            sent.take(3).map { it.second })
        assertEquals("91 m · Exit 2", sent[5].first.body)
    }

    @Test fun changedStreetAndDeferredThresholdRespectMinimumGap() {
        feed(listOf("Turn left onto A", "500 m"), 0)
        feed(listOf("Turn left onto A", "200 m"), 1000)
        feed(listOf("Turn left onto A", "199 m"), 4000)
        feed(listOf("Turn left onto A", "180 m"), 9000)
        feed(listOf("Turn left onto B", "180 m"), 10000)
        assertEquals(listOf("new instruction", "threshold 200 m", "new instruction"), sent.map { it.second })
    }

    @Test fun thresholdsOnlyWithSkippedDistancesAndWordStyle() {
        val settings = CueSettings(listOf(300, 75), 0, CueStyle.WORD, false)
        feed(listOf("Slight right", "1 km"), 0, settings)
        assertTrue(sent.isEmpty())
        feed(listOf("Slight right", "60 m"), 1000, settings)
        feed(listOf("Slight right", "55 m"), 2000, settings)
        assertEquals(listOf(Cue("Slight right", "60 m") to "threshold 75 m"), sent)
    }

    @Test fun failedDeliveryDoesNotConsumeInstruction() {
        val fields = listOf("Continue straight")
        engine.accept(NavigationParser.parse(fields), 0L, CueSettings()) { _, _ -> false }
        feed(fields, 1)
        assertEquals("new instruction", sent.single().second)
    }

    @Test fun identicalTurnsResetOnlyAboveThirtyMetresFromThePreviousUpdate() {
        val times = listOf("20 m", "45 m", "75 m", "105.1 m", "50 m")
        times.forEachIndexed { index, distance -> feed(listOf("Turn right", distance), index * 5_000L) }
        assertEquals(listOf("new instruction", "new instruction", "threshold 50 m"), sent.map { it.second })
        assertEquals(listOf("20 m", "105 m", "50 m"), sent.map { it.first.body })
    }

    @Test fun missingDistanceDoesNotBridgeTwoNonconsecutiveMeasurements() {
        feed(listOf("Turn right", "10 m"), 0)
        feed(listOf("Turn right"), 5000)
        feed(listOf("Turn right", "150 m"), 10000)
        assertEquals(1, sent.size)
    }

    @Test fun changedInstructionWordingCanKeepTheSameArrow() {
        feed(listOf("Slight right"), 0)
        feed(listOf("Turn slightly right"), 15000)
        assertEquals(listOf("new instruction", "new instruction"), sent.map { it.second })
    }

    @Test fun fittedTextKeepsWholeCharactersAndFinalEllipsis() {
        val name = "x".repeat(38) + "🚲" + " Park"
        val cue = Cue.format(Instruction(Maneuver.LEFT, name, null), CueStyle.ARROW)
        assertEquals(Cue("←", "x".repeat(38) + "…"), cue)
        for (style in CueStyle.entries) for (maneuver in Maneuver.entries) {
            val sample = Cue.format(Instruction(maneuver, name, 1200.0), style)
            assertTrue(sample.title.length <= 16)
            assertTrue(sample.body.length <= 40)
            assertTrue(sample.body.startsWith("1200 m · "))
            assertTrue(sample.body.endsWith("…"))
        }
    }

    @Test fun duplicateWindowUsesFinalTitleAndBodyAcrossInterveningCues() {
        val history = RecentCues()
        val a = Cue("←", "A")
        val b = Cue("←", "B")
        assertFalse(history.contains(a, 0))
        history.record(a, 0)
        assertFalse(history.contains(b, 4000))
        history.record(b, 4000)
        assertTrue(history.contains(a.copy(), 9999))
        assertFalse(history.contains(a, 10000))
        assertTrue(history.contains(b, 10000))
    }

    @Test fun replacementNotificationUsesSameMinimumGap() {
        val interval = CueInterval()
        val first = CueEngine(interval)
        val replacement = CueEngine(interval)
        val post = { cue: Cue, reason: String -> sent.add(cue to reason) }
        first.accept(NavigationParser.parse(listOf("Turn left")), 0, CueSettings(), post)
        replacement.accept(NavigationParser.parse(listOf("Turn right")), 1000, CueSettings(), post)
        assertEquals(1, sent.size)
        replacement.accept(NavigationParser.parse(listOf("Turn right")), 4000, CueSettings(), post)
        assertEquals(2, sent.size)
    }

    @Test fun redactionMasksStreetNamesMadeOfNavigationWords() {
        assertEquals("Turn left onto [redacted]", NavigationParser.redact("Turn left onto Keep Right"))
        assertEquals("[redacted]", NavigationParser.redact("Meet Alice at the fork"))
        assertEquals("In 1,2 km, turn right onto [redacted]", NavigationParser.redact("In 1,2 km, turn right onto Left"))
    }

    @Test fun exportedCaptureDropsAddressesTimesAndUnknownRemoteText() {
        val sample = MapsCapture("200 m", "Turn left onto Cedar Lane", "12:30", null, null,
            "private category", true, 12345, listOf(LayoutCapture("bigContentView", listOf(ViewText("Alice's house")))))
        val export = sample.describe(redact = true)
        for (s in listOf("Cedar", "Lane", "12:30", "private category", "Alice", "house", "1970-")) {
            assertFalse(export.contains(s))
        }
        assertTrue(export.contains("200 m"))
        assertTrue(export.contains("Turn left onto"))
        assertTrue(export.contains("bigContentView[0] = [redacted]"))
        assertTrue(sample.describe().contains("Cedar Lane"))
    }
}
