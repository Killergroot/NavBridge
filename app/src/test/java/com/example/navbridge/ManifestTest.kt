package com.example.navbridge

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

class ManifestTest {
    private val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(File(requireNotNull(System.getProperty("navbridge.mergedManifest"))))
    private val online = requireNotNull(System.getProperty("navbridge.flavor")) == "online"
    private fun nodes(name: String) = doc.getElementsByTagName(name).let { list ->
        (0 until list.length).map { list.item(it) as Element }
    }
    private fun Element.attr(name: String) = getAttributeNS("http://schemas.android.com/apk/res/android", name)

    @Test fun onlyOnlineCanUseTheNetworkOrLocation() {
        val permissions = (nodes("uses-permission") + nodes("uses-permission-sdk-23")).map { it.attr("name") }
        assertTrue("android.permission.POST_NOTIFICATIONS" in permissions)
        assertFalse(permissions.any { it.contains("BLUETOOTH") || it.endsWith("ACCESS_BACKGROUND_LOCATION") })
        for (name in listOf("INTERNET", "ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION",
            "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_LOCATION")) {
            assertEquals(name, online, "android.permission.$name" in permissions)
        }
        if (!online) assertFalse(permissions.any { "LOCATION" in it || "NETWORK" in it })
        val ride = nodes("service").singleOrNull { it.attr("name").endsWith(".RideService") }
        assertEquals(online, ride != null)
        if (online) {
            assertEquals("location", ride!!.attr("foregroundServiceType"))
            assertEquals("false", nodes("application").single().attr("usesCleartextTraffic"))
            assertEquals("@xml/network_security_config", nodes("application").single().attr("networkSecurityConfig"))
        }
    }

    @Test fun onlyLauncherAndProtectedListenerAreExported() {
        val app = nodes("application").single()
        assertEquals("false", app.attr("allowBackup"))
        assertEquals("@xml/backup_rules", app.attr("fullBackupContent"))
        assertEquals("@xml/data_extraction_rules", app.attr("dataExtractionRules"))
        val components = listOf("activity", "activity-alias", "service", "receiver", "provider").flatMap(::nodes)
        assertTrue(components.all { it.attr("exported") in setOf("true", "false") })
        assertEquals(setOf("com.example.navbridge.MainActivity", "com.example.navbridge.NavBridgeService"),
            components.filter { it.attr("exported") == "true" }.map { it.attr("name") }.toSet())
        assertEquals("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE",
            nodes("service").single { it.attr("name").endsWith(".NavBridgeService") }.attr("permission"))
    }
}
