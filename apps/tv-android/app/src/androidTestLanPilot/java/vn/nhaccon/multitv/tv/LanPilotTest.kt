package vn.nhaccon.multitv.tv

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.cert.CertificateException
import java.util.UUID
import java.util.Calendar
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

@RunWith(AndroidJUnit4::class)
class LanPilotTest {
    @Test fun actualPinnedTlsPairingAndReplay() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var qr = ""
        instrumentation.runOnMainSync {
            qr = LanPilot.beginValidation(instrumentation.targetContext)
        }
        try {
            val (tag, host, port, pin, invitation) = qr.split("|")
            val deviceId = qr.split("|")[5]
            assertEquals("nc1", tag)
            val trust = object : X509TrustManager {
                override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
                    throw CertificateException("Not a server")
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                    val actual = MessageDigest.getInstance("SHA-256").digest(chain!![0].encoded)
                        .joinToString("") { "%02x".format(it.toInt() and 255) }
                    if (actual != pin) throw CertificateException("Pin mismatch")
                }
            }
            val tls = SSLContext.getInstance("TLSv1.2").apply { init(null, arrayOf(trust), null) }
            fun request(op: String, token: String, command: JSONObject? = null): JSONObject? {
                val req = JSONObject().put("op", op).put("token", token)
                if (command != null) req.put("command", command)
                (tls.socketFactory.createSocket(host, port.toInt()) as SSLSocket).use { socket ->
                    socket.useClientMode = true
                    socket.enabledProtocols = arrayOf("TLSv1.2")
                    socket.soTimeout = 7000
                    socket.startHandshake()
                    socket.outputStream.write((req.toString() + "\n").toByteArray(Charsets.UTF_8))
                    socket.outputStream.flush()
                    return socket.inputStream.bufferedReader().readLine()?.let(::JSONObject)
                }
            }
            assertNull(request("status", invitation))
            assertNull(request("usage", invitation))
            val pair = checkNotNull(request("pair", invitation))
            val credential = pair.getString("credential")
            assertNotEquals(invitation, credential)
            assertNull(request("pair", invitation))
            val initial = checkNotNull(request("status", credential))
            assertEquals(1, initial.getInt("usage_report_v"))
            val previous = checkNotNull(request("usage", credential)).getJSONObject("today").getLong("total_ms")
            // Controlled fixture through the exact runtime Store, not simulated
            // Admin data. Physical playback remains a separate acceptance step.
            instrumentation.runOnMainSync {
                val store = Store(instrumentation.targetContext)
                val testClock = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 12) }
                store.setEnabled("com.example.pilotvideo", true)
                store.addUsage(25_000L, testClock, "com.example.pilotvideo")
            }
            val usage = checkNotNull(request("usage", credential))
            assertEquals(7, usage.getJSONArray("days").length())
            assertEquals(previous + 25_000L, usage.getJSONObject("today").getLong("total_ms"))
            val apps = usage.getJSONObject("today").getJSONArray("apps")
            assertTrue((0 until apps.length()).any { apps.getJSONObject(it).getString("package") == "com.example.pilotvideo" })
            assertTrue(usage.toString().toByteArray(Charsets.UTF_8).size < 8192)
            val now = System.currentTimeMillis() / 1000
            val cmd = JSONObject().put("schema_version", 1).put("device_id", deviceId)
                .put("command_id", UUID.randomUUID().toString()).put("issued_at", now)
                .put("expires_at", now + 90).put("type", "GRANT_MINUTES")
                .put("target_local_date", initial.getString("date"))
                .put("payload", JSONObject().put("minutes", 15))
            val first = checkNotNull(request("command", credential, cmd))
            assertEquals("APPLIED", first.getString("outcome"))
            assertEquals(initial.getInt("bonus") + 15, first.getInt("bonus"))
            val replay = checkNotNull(request("command", credential, cmd))
            assertEquals(first.getInt("bonus"), replay.getInt("bonus"))
            assertNull(request("status", "wrong"))
            assertNull(request("usage", "wrong"))
            val reset = JSONObject(cmd.toString()).put("command_id", UUID.randomUUID().toString())
                .put("type", "RESET_TODAY").put("payload", JSONObject())
            val receipt = checkNotNull(request("command", credential, reset))
            assertEquals("APPLIED", receipt.getString("outcome"))
            assertEquals(0L, receipt.getLong("used_ms"))
            assertEquals(previous + 25_000L, checkNotNull(request("usage", credential)).getJSONObject("today").getLong("total_ms"))
            instrumentation.runOnMainSync { Store(instrumentation.targetContext).clearUsageHistory() }
            assertEquals(0L, checkNotNull(request("usage", credential)).getJSONObject("today").getLong("total_ms"))
        } finally {
            instrumentation.runOnMainSync { LanPilot.stopValidation() }
        }
    }
}
