package com.example.navbridge

import org.junit.Assert.assertEquals
import org.junit.Test

class ListenerTest {
    @Test fun ignoresEverythingButThePackageOfOtherApps() {
        class FakeNotification(val packageName: String) {
            val extras: Nothing get() = error("extras read")
            val views: Nothing get() = error("views read")
            val timestamp: Nothing get() = error("timestamp read")
            val text: Nothing get() = error("text read")
        }
        val other = FakeNotification("com.google.android.apps.maps.other")
        var calls = 0
        mapsOnly(other.packageName) {
            calls++
            other.extras
        }
        assertEquals(0, calls)
        mapsOnly("com.google.android.apps.maps") { calls++ }
        assertEquals(1, calls)
    }
}
