package com.example.navbridge

import org.junit.Assert.*
import org.junit.Test

class PrivacyTest {
    private fun sample(street: String = "Cedar Lane") = MapsCapture(
        "Turn left onto $street", "12.345678, -98.765432", "Arrive 15:28", "5 min", "key=FAKE_KEY_123",
        "navigation", true, 123456789, listOf(
            LayoutCapture("contentView", listOf(ViewText(street, "street_name"), ViewText("200 m"))),
            LayoutCapture("headsUpContentView", listOf(ViewText("FAKE_KEY_123", "FAKE_KEY_123"))),
            LayoutCapture("untrusted location 12.345678", status = street)
        )
    )

    @Test fun defaultBufferAndExportOnlyRetainRecognizedPublicFields() {
        val ring = DiagnosticBuffer()
        ring.record(sample())
        ring.recordCue(Cue("← Left", "200 m · Cedar Lane"), "new instruction")
        assertFalse(ring.showRaw)
        for (text in listOf(ring.lastMaps!!, ring.lastCue!!, ring.export!!)) {
            for (privateValue in listOf("Cedar", "Lane", "12.345678", "-98.765432", "15:28",
                "Arrive", "5 min", "FAKE_KEY_123", "1970", "123456789")) {
                assertFalse(privateValue, text.contains(privateValue))
            }
            assertTrue(text.contains("200 m"))
            assertTrue(text.contains("X"))
        }
    }

    @Test fun rawModeIsProspectiveAndDoesNotAffectExportOrSurviveClosing() {
        val ring = DiagnosticBuffer()
        ring.record(sample())
        ring.showRaw = true
        assertFalse(ring.lastMaps!!.contains("Cedar"))
        ring.record(sample())
        assertTrue(ring.lastMaps!!.contains("Cedar"))
        assertFalse(ring.export!!.contains("Cedar"))
        assertFalse(ring.export!!.contains("FAKE_KEY_123"))
        ring.showRaw = false
        ring.showRaw = true
        assertFalse(ring.lastMaps!!.contains("Cedar"))
        ring.clear()
        assertFalse(ring.showRaw)
        assertNull(ring.export)
    }

    @Test fun ringEvictsEventsAcrossTypesAndClearsAllEntries() {
        val ring = DiagnosticBuffer()
        ring.record(sample())
        repeat(50) { ring.recordCue(Cue("← Left", "Test cue"), "manual test") }
        assertEquals(50, ring.size)
        assertNull(ring.export)
        assertNull(ring.lastMaps)
        ring.clear()
        assertEquals(0, ring.size)
        assertNull(ring.lastCue)
    }
}
