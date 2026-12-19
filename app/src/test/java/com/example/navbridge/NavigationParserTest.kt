package com.example.navbridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

internal data class ExpectedCue(val maneuver: Maneuver, val detail: String, val metres: Int?)

@RunWith(Parameterized::class)
internal class NavigationParserTest(
    private val fields: List<String>,
    private val expected: ExpectedCue?
) {
    @Test fun parsesUnverifiedSyntheticFields() {
        val step = NavigationParser.parse(fields)
        assertEquals(expected, step?.let { ExpectedCue(it.maneuver, it.detail, it.metres) })
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "unverified {index}: {0}")
        fun samples(): List<Array<Any?>> = listOf(
            arrayOf(listOf("200 m", "Turn left onto X"), ExpectedCue(Maneuver.LEFT, "X", 200)),
            arrayOf(listOf("Slight right", "1.2 km"), ExpectedCue(Maneuver.SLIGHT_RIGHT, "", 1200)),
            arrayOf(listOf("5 min", "Continue straight"), ExpectedCue(Maneuver.STRAIGHT, "", null)),
            arrayOf(listOf("500 ft", "Keep left at the fork"), ExpectedCue(Maneuver.KEEP_LEFT, "", 152)),
            arrayOf(listOf("0.5 mi", "Make a U-turn"), ExpectedCue(Maneuver.U_TURN, "", 805)),
            arrayOf(listOf("100 yd", "At the roundabout take the 2nd exit"), ExpectedCue(Maneuver.ROUNDABOUT, "Exit 2", 91)),
            arrayOf(listOf("Arrive at destination"), ExpectedCue(Maneuver.ARRIVE, "", null)),
            arrayOf(listOf("in 1,2 km, turn right onto Path 2"), ExpectedCue(Maneuver.RIGHT, "Path 2", 1200)),
            arrayOf(listOf("Slight left in 50 m"), ExpectedCue(Maneuver.SLIGHT_LEFT, "", 50)),
            arrayOf(listOf("50\u202fm\nKeep right at the fork"), ExpectedCue(Maneuver.KEEP_RIGHT, "", 50)),
            arrayOf(listOf("SHARP LEFT", "sharp left", "0,5 MI"), ExpectedCue(Maneuver.SHARP_LEFT, "", 805)),
            arrayOf(listOf("turn sharp right onto North Road"), ExpectedCue(Maneuver.SHARP_RIGHT, "North Road", null)),
            arrayOf(listOf("Turn left", "Turn left onto X", "20 m"), ExpectedCue(Maneuver.LEFT, "X", 20)),
            arrayOf(listOf("Turn left", "5 min · 12 km"), ExpectedCue(Maneuver.LEFT, "", null)),
            arrayOf(listOf("Turn right", "5 m", "6 km"), ExpectedCue(Maneuver.RIGHT, "", null)),
            arrayOf(listOf("In 30 m, turn left", "6 km"), ExpectedCue(Maneuver.LEFT, "", 30)),
            arrayOf(listOf("At the roundabout, take the 3rd exit onto Mill Road"), ExpectedCue(Maneuver.ROUNDABOUT, "Exit 3 · Mill Road", null)),
            arrayOf(listOf("Make a U‑turn"), ExpectedCue(Maneuver.U_TURN, "", null)),
            arrayOf(listOf("Continue straight", "200 meters away"), ExpectedCue(Maneuver.STRAIGHT, "", null)),
            arrayOf(listOf("Turn left", "Turn right"), null),
            arrayOf(listOf("Turn left onto A", "Turn left onto B"), null),
            arrayOf(listOf("5 min"), null),
            arrayOf(listOf("200 m"), null),
            arrayOf(listOf("The store is on the right"), null),
            arrayOf(emptyList<String>(), null)
        )
    }
}

class DistanceTest {
    @Test fun extractsOnlySupportedDistances() {
        assertEquals(200, NavigationParser.distanceMetres("200 m"))
        assertEquals(1200, NavigationParser.distanceMetres("1.2 km"))
        assertEquals(152, NavigationParser.distanceMetres("500 ft"))
        assertEquals(805, NavigationParser.distanceMetres("0.5 mi"))
        assertEquals(23, NavigationParser.distanceMetres("25 yd"))
        assertEquals(250, NavigationParser.distanceMetres("0,25 km"))
        assertNull(NavigationParser.distanceMetres("5 min"))
        assertNull(NavigationParser.distanceMetres("999999999999 km"))
    }
}

class MapsCaptureTest {
    // Observed on the user's phone. No timestamp or RemoteViews text was supplied.
    private val observed = MapsCapture(title = "Turn right", text = null, subText = "Arrive 15:28",
        bigText = null, bigTitle = null, category = "navigation", ongoing = true, timestamp = 0L)

    @Test fun observedMapsExtrasProduceDirectionOnlyCue() {
        val step = requireNotNull(observed.instruction)
        assertEquals(Cue("→ Right", ""), Cue.format(step, CueStyle.ARROW_WORD))
        assertNull(step.metres)
        assertEquals("", step.street)
        val raw = observed.describe()
        for (field in listOf("title = Turn right", "subText = Arrive 15:28", "category = navigation",
            "isOngoing = true", "Parsed cue = direction only", "Turn distance = not found", "Street = not found")) {
            assertTrue(field, raw.contains(field))
        }
    }

    @Test fun unverifiedLayoutsEnrichObservedExtrasAndRemainTraceableInExport() {
        val capture = observed.copy(layouts = listOf(
            LayoutCapture("contentView", listOf(ViewText("Turn right"), ViewText("200 m"))),
            LayoutCapture("bigContentView", listOf(ViewText("200 m"))),
            LayoutCapture("headsUpContentView", listOf(ViewText("Broadway", "street_name")))
        ))
        val step = requireNotNull(capture.instruction)
        assertEquals(Cue("→ Right", "200 m · Broadway"), Cue.format(step, CueStyle.ARROW_WORD))
        val raw = capture.describe()
        val export = capture.describe(redact = true)
        for (value in listOf("contentView[1] = 200 m", "bigContentView[0] = 200 m", "headsUpContentView[0] (street_name)")) {
            assertTrue(raw.contains(value))
            assertTrue(export.contains(value))
        }
        assertTrue(raw.contains("Broadway"))
        assertFalse(export.contains("Broadway"))
        assertFalse(export.contains("15:28"))
    }

    @Test fun unverifiedDetachedAndCombinedStreetAndDistance() {
        for (fields in listOf(listOf("200 m", "Cedar Lane"), listOf("200 m · Cedar Lane"), listOf("200 m", "onto Broadway"))) {
            val capture = observed.copy(layouts = listOf(LayoutCapture("contentView", fields.map { ViewText(it) })))
            val step = requireNotNull(capture.instruction)
            assertEquals(200, step.metres)
            assertEquals(if (fields.last() == "onto Broadway") "Broadway" else "Cedar Lane", step.street)
        }
        val step = requireNotNull(observed.copy(bigText = "1.2 km", text = "Mill Road").instruction)
        assertEquals("Mill Road", step.street)
        assertEquals(1200, step.metres)
    }

    @Test fun unverifiedEtaUpdatesDoNotChangeInstructionIdentity() {
        val changed = observed.copy(subText = "Arrive 15:29")
        val engine = CueEngine()
        val sent = mutableListOf<Cue>()
        for ((i, capture) in listOf(observed, changed).withIndex()) {
            engine.accept(capture.instruction, i * 15_000L, CueSettings()) { cue, _ -> sent.add(cue) }
        }
        assertEquals(listOf(Cue("→ Right", "")), sent)
        assertEquals(observed.instruction?.key, observed.copy(subText = "on Test Road").instruction?.key)
    }
}
