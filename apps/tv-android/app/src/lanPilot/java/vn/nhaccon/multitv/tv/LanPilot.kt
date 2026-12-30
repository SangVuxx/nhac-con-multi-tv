package vn.nhaccon.multitv.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONArray
import org.json.JSONObject
import vn.nhaccon.multitv.tv.control.DailyCommandProcessor
import vn.nhaccon.multitv.tv.control.DailyWireCodec
import vn.nhaccon.multitv.tv.control.TransactionalState
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.security.spec.ECGenParameterSpec
import java.math.BigInteger
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.security.auth.x500.X500Principal

/**
 * Explicitly enabled development LAN session. QR is a one-use, high-entropy invitation
 * plus TV TLS pin. A locally approved session lasts at most one hour and never resumes
 * after process death. No cloud access, rediscovery, public binding or persistent phone token.
 */
internal object LanPilot {
    private val main = Handler(Looper.getMainLooper())
    private val random = SecureRandom()
    private const val ALIAS = "nhaccon-lan-pilot-session-v3"
    private const val ACTOR = "lan-pilot-session"
    private const val MAX_FRAME = 8192
    @Volatile private var active: Session? = null

    private fun token() = Base64.encodeToString(ByteArray(32).also(random::nextBytes),
        Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    private fun equal(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun privateV4(ip: InetAddress): Boolean {
        if (ip !is Inet4Address) return false
        val a = ip.address.map { it.toInt() and 255 }
        return a[0] == 10 || (a[0] == 172 && a[1] in 16..31) || (a[0] == 192 && a[1] == 168)
    }
    private fun subnet(a: InetAddress, b: InetAddress, prefix: Int): Boolean {
        if (!privateV4(b) || prefix !in 1..32) return false
        for (i in 0 until prefix) {
            val mask = 1 shl (7 - i % 8)
            if ((a.address[i / 8].toInt() and mask) != (b.address[i / 8].toInt() and mask)) return false
        }
        return true
    }
    private fun database(context: Context) = TransactionalState.open(context, "trial-${BuildConfig.TRIAL_MINUTES}")
    private fun device(context: Context): String {
        val prefs = context.getSharedPreferences("lan-pilot-identity", Context.MODE_PRIVATE)
        return prefs.getString("id", null) ?: UUID.randomUUID().toString().also {
            check(prefs.edit().putString("id", it).commit())
        }
    }

    fun show(activity: Activity) {
        if (!BuildConfig.LAN_PILOT || !BuildConfig.TRANSACTIONAL_STORE) return
        if (active != null) {
            AlertDialog.Builder(activity).setTitle("Phiên Admin Wi-Fi đang bật")
                .setMessage("Phiên tối đa 60 phút. Dừng phiên sẽ ngắt quyền của điện thoại đang kết nối.")
                .setPositiveButton("Dừng phiên") { _, _ -> active?.let(::stop) }
                .setNegativeButton("Đóng", null).show()
            return
        }
        AlertDialog.Builder(activity).setTitle("Cho phép Admin Mobile")
            .setMessage("Chỉ quét mã bằng điện thoại của bố mẹ trên cùng Wi-Fi. Mã dùng một lần trong 2 phút. Quyền điều khiển tối đa 60 phút; không chia sẻ ảnh mã.")
            .setNegativeButton("Hủy", null).setPositiveButton("Bật phiên thử") { _, _ ->
                try {
                    val s = start(activity.applicationContext)
                    try { showQr(activity, s) } catch (e: Exception) { stop(s); throw e }
                } catch (_: Exception) {
                    AlertDialog.Builder(activity).setTitle("Không mở được kết nối")
                        .setMessage("Kiểm tra TV đã vào Wi-Fi/LAN riêng, ngày giờ đúng và thử lại.").setPositiveButton("OK", null).show()
                }
            }.show()
    }

    private fun showQr(activity: Activity, s: Session) {
        val code = s.qr()
        val matrix = QRCodeWriter().encode(code, BarcodeFormat.QR_CODE, 480, 480)
        val pixels = IntArray(480 * 480) { i -> if (matrix[i % 480, i / 480]) Color.BLACK else Color.WHITE }
        val bitmap = Bitmap.createBitmap(pixels, 480, 480, Bitmap.Config.ARGB_8888)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(activity).apply { text = "Quét trong Admin Mobile · ${s.address.hostAddress}\nMã hết hạn sau 2 phút."; textSize = 18f })
            addView(ImageView(activity).apply { setImageBitmap(bitmap); adjustViewBounds = true },
                LinearLayout.LayoutParams(360, 360))
        }
        val dialog = AlertDialog.Builder(activity).setTitle("Ghép nối TV").setView(content)
            .setPositiveButton("Đóng", null).setNegativeButton("Dừng phiên") { _, _ -> stop(s) }.create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        main.postDelayed({ if (dialog.isShowing) dialog.dismiss() }, 120_000)
    }

    @android.annotation.SuppressLint("MissingPermission") // Permission exists only in the opt-in LAN pilot manifest.
    private fun start(context: Context): Session {
        check(active == null)
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = checkNotNull(manager.activeNetwork)
        val caps = checkNotNull(manager.getNetworkCapabilities(network))
        check(!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)))
        val link = checkNotNull(manager.getLinkProperties(network)?.linkAddresses?.firstOrNull { privateV4(it.address) })
        // Pilot identity is ephemeral, not a long-term device credential. The
        // key pair and self-signed certificate live only in process memory;
        // the administrator verifies the exact new certificate from the QR.
        val pair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"), random)
        }.generateKeyPair()
        val subject = X500Principal("CN=Nhac Con LAN Pilot")
        val wall = System.currentTimeMillis()
        val cert = JcaX509CertificateConverter().getCertificate(
            JcaX509v3CertificateBuilder(subject, BigInteger(128, random).setBit(127),
                Date(wall - 86_400_000), Date(wall + 86_400_000), subject, pair.public)
                .build(JcaContentSignerBuilder("SHA256withECDSA").build(pair.private)))
        cert.verify(pair.public)
        val pass = token().toCharArray()
        val keyStore = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry(ALIAS, pair.private, pass, arrayOf(cert))
        }
        val km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keyStore, pass) }
        pass.fill('\u0000')
        val tls = SSLContext.getInstance("TLS").apply { init(km.keyManagers, null, random) }
        val server = tls.serverSocketFactory.createServerSocket() as SSLServerSocket
        try {
            server.useClientMode = false
            server.enabledProtocols = arrayOf("TLSv1.2")
            // Require forward-secret authenticated encryption.
            server.enabledCipherSuites = server.supportedCipherSuites.filter {
                it.startsWith("TLS_ECDHE_ECDSA_WITH_AES_") && it.contains("_GCM_")
            }.toTypedArray().also { check(it.isNotEmpty()) }
            server.bind(InetSocketAddress(link.address, 0), 4)
            server.soTimeout = 1000
            val s = Session(context, server, link.address, link.prefixLength, device(context),
                digest(cert.encoded))
            database(context).revokeController(ACTOR)
            active = s
            main.postDelayed({ if (active === s) stop(s) }, 3_600_000)
            main.postDelayed({ if (active === s && s.credential == null) stop(s) }, 120_000)
            Thread({ s.loop() }, "nhaccon-lan-pilot").apply { isDaemon = true }.start()
            return s
        } catch (e: Exception) { server.close(); throw e }
    }

    private fun stop(s: Session) {
        if (active !== s) return
        active = null
        s.credential = null
        runCatching { s.server.close() }
        runCatching { s.client?.close() }
        // The in-memory token is already invalidated even if persistence fails.
        runCatching { database(s.context).revokeController(ACTOR) }
    }

    // Local instrumentation seam. There is no exported activity or intent for this.
    internal fun beginValidation(context: Context): String {
        check(BuildConfig.LAN_PILOT && BuildConfig.DEBUG && Looper.myLooper() == Looper.getMainLooper())
        return start(context.applicationContext).qr()
    }
    internal fun stopValidation() {
        check(BuildConfig.LAN_PILOT && BuildConfig.DEBUG && Looper.myLooper() == Looper.getMainLooper())
        active?.let(::stop)
    }

    private class Session(val context: Context, val server: SSLServerSocket, val address: InetAddress,
                          val prefix: Int, val id: String, val pin: String) {
        val invite = token()
        fun qr() = "nc1|${address.hostAddress}|${server.localPort}|$pin|$invite|$id"
        private val start = SystemClock.elapsedRealtime()
        @Volatile var credential: String? = null
        @Volatile var client: SSLSocket? = null
        fun live() = active === this && SystemClock.elapsedRealtime() - start < 3_600_000
        fun loop() {
            try {
                while (live()) {
                    val socket = try { server.accept() as SSLSocket }
                        catch (_: java.net.SocketTimeoutException) { continue }
                    client = socket
                    socket.use {
                        try {
                            if (!live() || !subnet(address, socket.inetAddress, prefix)) {
                                android.util.Log.w("NhacConLanPilot", "Rejected non-LAN or expired peer")
                                return@use
                            }
                            socket.useClientMode = false
                            socket.soTimeout = 5000
                            val deadline = SystemClock.elapsedRealtime() + 8000
                            // A watchdog bounds handshake even with slowly streamed bytes.
                            val close = Runnable { runCatching { socket.close() } }
                            main.postDelayed(close, 8000)
                            try {
                                try { socket.startHandshake() } catch (e: javax.net.ssl.SSLException) {
                                    // TLS error only, before decoding any application data.
                                    android.util.Log.w("NhacConLanPilot", "TLS handshake failed: ${e.javaClass.simpleName}: ${e.message}")
                                    throw e
                                }
                                val buffer = java.io.ByteArrayOutputStream()
                                val input = socket.inputStream
                                while (buffer.size() < MAX_FRAME && SystemClock.elapsedRealtime() < deadline) {
                                    val c = input.read()
                                    check(c >= 0)
                                    if (c == 10) break
                                    buffer.write(c)
                                }
                                check(buffer.size() in 1 until MAX_FRAME && SystemClock.elapsedRealtime() < deadline)
                                val request = JSONObject(buffer.toString("UTF-8"))
                                val task = FutureTask { dispatch(request) }
                                main.post(task)
                                val reply = try { task.get(5, TimeUnit.SECONDS) }
                                    catch (e: Exception) { task.cancel(false); throw e }
                                socket.outputStream.write((reply.toString() + "\n").toByteArray(Charsets.UTF_8))
                                socket.outputStream.flush()
                            } finally { main.removeCallbacks(close) }
                        } catch (_: Exception) { /* Fail closed, never log credentials. */ }
                    }
                    client = null
                }
            } catch (_: Exception) { /* Server shutdown or network lost. */ }
            finally { main.post { if (active === this) stop(this) } }
        }

        private fun state(): JSONObject {
            val store = Store(context)
            val now = Calendar.getInstance()
            val today = store.today(now)
            return JSONObject().put("ok", true).put("device_id", id)
                .put("date", today.date).put("limit", today.limit).put("bonus", today.bonusMinutes)
                .put("used_ms", today.usedMs).put("remaining_ms", if (today.free) JSONObject.NULL else today.remainingMs)
                .put("free", today.free).put("manual_lock", store.manual)
                .put("reason", store.reason(now, today)?.reason?.name ?: "NONE")
                .put("usage_report_v", 1)
        }
        private fun usageReport(): JSONObject {
            val now = Calendar.getInstance()
            val report = Store(context).usageHistory(now)
            val pm = context.packageManager
            fun label(id: String): String = runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(id, 0)).toString()
            }.getOrDefault(id).replace(Regex("[\\p{Cntrl}]"), "").trim().take(40).ifEmpty { id.take(40) }
            fun breakdown(value: UsageHistory.Breakdown): JSONObject {
                val apps = JSONArray()
                value.apps.forEach { app ->
                    apps.put(JSONObject().put("label", label(app.id)).put("package", app.id).put("ms", app.ms))
                }
                return JSONObject().put("total_ms", value.totalMs).put("other_ms", value.otherMs).put("apps", apps)
            }
            val days = JSONArray()
            report.days.forEach { day ->
                days.put(JSONObject().put("date", day.date).put("ms", day.ms ?: JSONObject.NULL))
            }
            return JSONObject().put("ok", true).put("device_id", id).put("report_v", 1)
                .put("days", days).put("today", breakdown(report.today))
                .put("week", breakdown(report.week))
                .put("since", report.since ?: JSONObject.NULL)
        }

        private fun dispatch(request: JSONObject): JSONObject {
            check(live())
            val supplied = request.getString("token")
            val op = request.getString("op")
            if (op == "pair") {
                check(request.length() == 2 && credential == null &&
                    SystemClock.elapsedRealtime() - start < 120_000 && equal(invite, supplied))
                database(context).registerApprovedController(ACTOR)
                val issued = token()
                credential = issued
                return state().put("credential", issued)
            }
            val authenticated = credential
            check(authenticated != null && equal(authenticated, supplied))
            if (op == "status") { check(request.length() == 2); return state() }
            if (op == "usage") { check(request.length() == 2); return usageReport() }
            if (op == "command") {
                check(request.length() == 3)
                fun map(obj: JSONObject): Map<String, Any> = obj.keys().asSequence().associateWith { key ->
                    val value = obj.get(key)
                    if (value is JSONObject) map(value) else value
                }
                val command = DailyWireCodec.decode(map(request.getJSONObject("command")))
                val clock = Calendar.getInstance()
                val receipt = DailyCommandProcessor(id, Store(context).dailyCommandStore(clock))
                    .execute(command, ACTOR, clock.timeInMillis / 1000, GuardLogic.date(clock))
                return state().put("outcome", receipt.outcome.name).put("receipt_reason", receipt.reason.name)
                    .put("command_id", receipt.commandId)
            }
            throw IllegalArgumentException("Unknown operation")
        }
    }
}
