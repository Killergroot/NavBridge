package com.example.navbridge

import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.net.InetSocketAddress
import java.net.URL
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import org.json.JSONException
import org.junit.Assert.*
import org.junit.Test

class LocalHttpsTest {
    // Only this JVM test uses a temporary loopback server and a private JDK trust store.
    // No certificate, key, or network client override is packaged with the application.
    @Test fun productionReaderLimitsFixedAndChunkedBodiesAndIgnoresUntrustedText() {
        val folder = Files.createTempDirectory("navbridge-https")
        val file = folder.resolve("loopback.p12")
        val password = UUID.randomUUID().toString()
        val oldProps = listOf("javax.net.ssl.trustStore", "javax.net.ssl.trustStorePassword").associateWith(System::getProperty)
        val server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val tool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString()
            val process = ProcessBuilder(tool, "-genkeypair", "-alias", "test", "-keyalg", "EC",
                "-storetype", "PKCS12", "-keystore", file.toString(), "-storepass", password,
                "-validity", "1", "-dname", "CN=localhost", "-ext", "SAN=IP:127.0.0.1")
                .redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            assertEquals(output, 0, process.waitFor())
            val keys = KeyStore.getInstance("PKCS12").apply {
                Files.newInputStream(file).use { load(it, password.toCharArray()) }
            }
            System.setProperty("javax.net.ssl.trustStore", file.toString())
            System.setProperty("javax.net.ssl.trustStorePassword", password)
            val km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            km.init(keys, password.toCharArray())
            server.httpsConfigurator = HttpsConfigurator(SSLContext.getInstance("TLS").apply {
                init(km.keyManagers, null, null)
            })
            val calls = AtomicInteger()
            var agent: String? = null
            val large = " ".repeat(1_000_001) + "{}"
            server.createContext("/") { exchange ->
                exchange.use {
                    val path = exchange.requestURI.path
                    calls.incrementAndGet()
                    agent = exchange.requestHeaders.getFirst("User-Agent")
                    if (path == "/redirect") {
                        exchange.responseHeaders.set("Location", "http://127.0.0.1:${server.address.port}/forbidden")
                        exchange.sendResponseHeaders(302, -1)
                        return@use
                    }
                    val bytes = when (path) {
                        "/large", "/chunked" -> large
                        "/malformed" -> "{\"elements\":["
                        "/deep" -> "{\"elements\":" + "[".repeat(100) + "]".repeat(100) + "}"
                        "/trailing" -> "{}{}"
                        "/hostile" -> """{"url":"http://example.invalid","path":"../private",
                          "type":"abc\u0000\u202Edef","amenity":"${"x".repeat(1000)}",
                          "elements":[{"tags":{"amenity":"drinking_water","name":"evil\nfile:///data"},
                          "lat":0.001,"lon":0}]}"""
                        else -> "{}"
                    }.toByteArray()
                    exchange.sendResponseHeaders(200, if (path == "/chunked") 0 else bytes.size.toLong())
                    runCatching { exchange.responseBody.use { out -> out.write(bytes) } }
                }
            }
            server.start()
            val remote = OnlineSession(InfoId.PLACES)
            fun request(path: String) = remote.download(URL("https://127.0.0.1:${server.address.port}/$path"))
            val json = request("hostile")
            assertEquals("NavBridge/1.0", agent)
            assertEquals("abcdef", json.getString("type"))
            assertEquals(64, json.getString("amenity").length)
            for (value in listOf("evil", "file:", "http:", "../")) assertFalse(json.toString().contains(value))
            val fix = RideFix(GeoPoint(0.0, 0.0), 0, null, null)
            assertEquals(listOf("Water 111 m"), ProviderData.places(json, fix, setOf(Place.WATER), false))
            for (path in listOf("large", "chunked", "malformed", "deep", "trailing")) {
                assertThrows(path, JSONException::class.java) { request(path) }
            }
            assertThrows(java.io.IOException::class.java) { request("redirect") }
            assertThrows(java.io.IOException::class.java) { remote.download(URL("http://127.0.0.1/")) }
            assertEquals(7, calls.get())
        } finally {
            server.stop(0)
            oldProps.forEach { (name, previous) ->
                if (previous == null) System.clearProperty(name) else System.setProperty(name, previous)
            }
            Files.deleteIfExists(file)
            Files.deleteIfExists(folder)
        }
    }
}
