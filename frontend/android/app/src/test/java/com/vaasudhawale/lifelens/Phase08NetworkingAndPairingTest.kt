package com.vaasudhawale.lifelens

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import com.vaasudhawale.lifelens.networking.CredentialStore
import com.vaasudhawale.lifelens.networking.LaptopConnectionState
import com.vaasudhawale.lifelens.networking.PairedLaptopRecord
import com.vaasudhawale.lifelens.networking.SecureLaptopClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase08NetworkingAndPairingTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        CredentialStore.listPairedLaptops(context).forEach {
            CredentialStore.forgetLaptop(context, it.laptopId)
        }
    }

    @Test
    fun credentialStore_encryptsTokensAndSupportsStateAndRemoval() {
        val rawToken = "ll_secret_token_for_unit_test_12345"
        val rec = PairedLaptopRecord(
            laptopId = "lap_test1",
            displayName = "Work Laptop",
            baseUrl = "https://work-laptop.ts.net",
            deviceId = "dev_abc123",
            scopes = listOf("search:read", "files:read", "preview:read"),
            connectionState = LaptopConnectionState.CONNECTED.wireName,
            pairedAt = 1_700_000_000_000L,
        )
        CredentialStore.savePairedLaptop(context, rec, rawToken)

        // Raw token must NOT appear in plaintext in SharedPreferences
        val prefs = context.getSharedPreferences("lifelens_secure_laptops", Context.MODE_PRIVATE)
        val storedCiphertext = prefs.getString("enc_tok_lap_test1", null)
        assertNotNull(storedCiphertext)
        assertNotEquals(rawToken, storedCiphertext)
        assertFalse(storedCiphertext!!.contains(rawToken))

        // Decryption recovers exact token
        assertEquals(rawToken, CredentialStore.getToken(context, "lap_test1"))

        // State transitions & forget
        CredentialStore.updateState(context, "lap_test1", LaptopConnectionState.ACCESS_REVOKED)
        assertEquals(LaptopConnectionState.ACCESS_REVOKED.wireName, CredentialStore.listPairedLaptops(context).first().connectionState)

        assertTrue(CredentialStore.forgetLaptop(context, "lap_test1"))
        assertNull(CredentialStore.getToken(context, "lap_test1"))
        assertTrue(CredentialStore.listPairedLaptops(context).isEmpty())
    }

    @Test
    fun secureLaptopClient_enforcesHttpsAndRejectsUnsafeUrls() {
        // Non-loopback cleartext HTTP must be rejected
        for (bad in listOf("http://192.168.1.50:8000", "http://my-laptop.ts.net", "https://user:pass@my-laptop.ts.net")) {
            try {
                SecureLaptopClient.validateAndNormalizeBaseUrl(bad)
                fail("Expected IllegalArgumentException for $bad")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
        }
        assertEquals("https://my-laptop.ts.net", SecureLaptopClient.validateAndNormalizeBaseUrl("https://my-laptop.ts.net/"))
        assertEquals("http://127.0.0.1:8000", SecureLaptopClient.validateAndNormalizeBaseUrl("http://127.0.0.1:8000"))
    }

    @Test
    fun secureLaptopClient_pairingSearchAndRevocationAgainstLoopbackServer() {
        val revoked = AtomicBoolean(false)
        val running = AtomicBoolean(true)
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val serverThread = thread(isDaemon = true) {
            while (running.get()) {
                val socket = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                try {
                    socket.use { sock ->
                        val reader = BufferedReader(InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8))
                        val requestLine = reader.readLine() ?: return@use
                        val path = requestLine.split(" ").getOrNull(1).orEmpty()
                        var authHeader: String? = null
                        var contentLength = 0
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            val colon = line.indexOf(':')
                            if (colon > 0) {
                                val name = line.substring(0, colon).trim()
                                val value = line.substring(colon + 1).trim()
                                if (name.equals("Authorization", ignoreCase = true)) {
                                    authHeader = value
                                } else if (name.equals("Content-Length", ignoreCase = true)) {
                                    contentLength = value.toIntOrNull() ?: 0
                                }
                            }
                        }
                        if (contentLength > 0) {
                            val buf = CharArray(contentLength)
                            var read = 0
                            while (read < contentLength) {
                                val n = reader.read(buf, read, contentLength - read)
                                if (n <= 0) break
                                read += n
                            }
                        }
                        val (statusLine, body) = when {
                            path.startsWith("/api/v1/remote/pair/request") ->
                                "200 OK" to """{"challenge_id":"chal_12345678","status":"pending_approval","device_name":"Pixel"}"""
                            path.startsWith("/api/v1/remote/pair/status/chal_12345678") ->
                                "200 OK" to """{"challenge_id":"chal_12345678","status":"approved","device_id":"dev_99","device_name":"Pixel","scopes":["search:read","files:read","preview:read"],"token":"ll_loopback_test_tok"}"""
                            path.startsWith("/api/v1/remote/search") -> {
                                if (revoked.get() || authHeader != "Bearer ll_loopback_test_tok") {
                                    "401 Unauthorized" to """{"detail":"Revoked"}"""
                                } else {
                                    "200 OK" to """{"query":"DAX","mode":"exact","results":[{"file_id":"f1","file_name":"bi_notes.md","file_type":"text","score":0.95,"snippet":"DAX CALCULATE","preview_path":"/api/v1/remote/files/f1/preview"}],"count":1}"""
                                }
                            }
                            else -> "404 Not Found" to """{"detail":"Not found"}"""
                        }
                        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
                        val headers = (
                            "HTTP/1.1 $statusLine\r\n" +
                                "Content-Type: application/json\r\n" +
                                "Content-Length: ${bodyBytes.size}\r\n" +
                                "Connection: close\r\n\r\n"
                            ).toByteArray(StandardCharsets.UTF_8)
                        val out = sock.getOutputStream()
                        out.write(headers)
                        out.write(bodyBytes)
                        out.flush()
                    }
                } catch (_: Exception) {
                    // Ignore closed test socket errors
                }
            }
        }
        try {
            val baseUrl = "http://127.0.0.1:${server.localPort}"
            val req = SecureLaptopClient.requestPairingApproval(baseUrl, "chal_12345678", "123456")
            assertEquals(200, req.statusCode)

            val paired = SecureLaptopClient.pollPairingStatus(context, baseUrl, "chal_12345678", "Test Laptop")
            assertNotNull(paired)

            val sr = SecureLaptopClient.searchLaptop(context, paired!!.laptopId, "DAX", "exact")
            assertEquals(200, sr.statusCode)
            assertEquals(1, sr.asJson()?.optInt("count"))

            // Simulate revocation on laptop -> Android transitions state to ACCESS_REVOKED
            revoked.set(true)
            val srRev = SecureLaptopClient.searchLaptop(context, paired.laptopId, "DAX", "exact")
            assertEquals(401, srRev.statusCode)
            assertEquals(
                LaptopConnectionState.ACCESS_REVOKED.wireName,
                CredentialStore.listPairedLaptops(context).first { it.laptopId == paired.laptopId }.connectionState,
            )
        } finally {
            running.set(false)
            runCatching { server.close() }
            serverThread.join(1000)
        }
    }
}
