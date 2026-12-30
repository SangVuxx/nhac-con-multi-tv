package vn.nhaccon.multitv.tv.cloud

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import vn.nhaccon.multitv.tv.BuildConfig
import vn.nhaccon.multitv.tv.control.DailyCommand
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

/** Real Android SDK talking exclusively to the host's demo Firebase emulators.
 * Fixtures simulate local consent, never claim actual QR pairing or TV execution. */
@RunWith(AndroidJUnit4::class)
class TvFirebaseBridgeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val bridges = mutableListOf<TvFirebaseBridge>()
    private val parentApps = mutableListOf<Pair<FirebaseApp, FirebaseFirestore>>()

    private fun <T> await(task: Task<T>): T = Tasks.await(task, 30, TimeUnit.SECONDS)
    private fun failTask(task: Task<*>) {
        try {
            await(task)
            fail("Expected failed SDK task")
        } catch (_: ExecutionException) {
            // A real server/validation error, not a timeout.
        }
    }
    private fun tv(): TvFirebaseBridge =
        TvFirebaseBridge.openForEmulatorTest(context).also(bridges::add)

    @After fun clean() {
        // Fixture users/docs are in a disposable demo emulator; no production state.
        bridges.forEach { await(it.close()) }
        parentApps.forEach { (app, db) ->
            try { await(db.terminate()) } finally { app.delete() }
        }
    }

    private data class Parent(val uid: String, val db: FirebaseFirestore)

    private fun parent(): Parent {
        val app = FirebaseApp.initializeApp(context, FirebaseOptions.Builder()
            .setProjectId("demo-nhac-con-multi-tv")
            .setApplicationId("1:1234567890:android:deadbeef")
            .setApiKey("demo-test-only").build(), "parent-test-" + UUID.randomUUID())
        val auth = FirebaseAuth.getInstance(app).apply { useEmulator("10.0.2.2", 9099) }
        val db = FirebaseFirestore.getInstance(app).apply { useEmulator("10.0.2.2", 8080) }
        parentApps.add(app to db)
        val email = UUID.randomUUID().toString() + "@example.test"
        val user = assertNotNullAndGet(await(auth.createUserWithEmailAndPassword(email, "Fixture-" + UUID.randomUUID())).user)
        await(user.sendEmailVerification())
        val connection = URL("http://10.0.2.2:9099/emulator/v1/projects/demo-nhac-con-multi-tv/oobCodes")
            .openConnection() as HttpURLConnection
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        val data = try {
            assertEquals(200, connection.responseCode)
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
        val codes = data.getJSONArray("oobCodes")
        val code = (0 until codes.length()).map { codes.getJSONObject(it) }.single {
            it.getString("email") == email && it.getString("requestType") == "VERIFY_EMAIL"
        }.getString("oobCode")
        await(auth.applyActionCode(code))
        await(user.reload())
        assertTrue(user.isEmailVerified)
        await(user.getIdToken(true))
        return Parent(user.uid, db)
    }

    private fun <T : Any> assertNotNullAndGet(value: T?): T {
        assertNotNull(value)
        return requireNotNull(value)
    }

    @Test fun enrollmentAndServerCandidateRespectTwoTvIsolationAndRevocation() {
        assertTrue(BuildConfig.FIREBASE_EMULATOR_TEST)
        assertEquals("vn.nhaccon.multitv.tv.emulator", context.packageName)
        assertFalse(context.assets.list("")!!.contains("google-services.json"))
        val owner = parent()
        val admin = parent()
        val family = owner.db.collection("families").document(owner.uid)
        await(family.set(mapOf("schema_version" to 1, "name" to "Fixture family",
            "created_at" to FieldValue.serverTimestamp())))
        await(family.collection("members").document(admin.uid).set(mapOf("active" to true, "role" to "admin")))

        val first = tv()
        val second = tv()
        val uid = await(first.obtainAnonymousTvUid())
        assertEquals(uid, await(first.obtainAnonymousTvUid()))
        val uid2 = await(second.obtainAnonymousTvUid())
        assertNotEquals(uid, uid2)
        val a = TvFirebaseBridge.Association(owner.uid, uid, UUID.randomUUID().toString(), "TV A")
        val b = TvFirebaseBridge.Association(owner.uid, uid2, UUID.randomUUID().toString(), "TV B")

        // Without a real matching offer the TV cannot create its binding.
        failTask(first.enrollAfterVerifiedLocalPairing(a))
        for (entry in listOf(a, b)) {
            await(family.collection("enrollments").document(entry.tvUid).set(mapOf(
                "device_id" to entry.deviceId, "created_at" to FieldValue.serverTimestamp(),
                "expires_at" to Timestamp(Timestamp.now().seconds + 110, 0))))
        }
        assertTrue(await(first.enrollAfterVerifiedLocalPairing(a)))
        assertFalse(await(first.enrollAfterVerifiedLocalPairing(a))) // duplicate enrollment is idempotent
        assertTrue(await(second.enrollAfterVerifiedLocalPairing(b)))

        fun command(entry: TvFirebaseBridge.Association): String {
            val id = UUID.randomUUID().toString()
            val issued = Timestamp.now().seconds
            val ref = admin.db.collection("families").document(owner.uid)
                .collection("devices").document(entry.tvUid).collection("commands").document(id)
            await(ref.set(mapOf("actor_uid" to admin.uid, "created_at" to FieldValue.serverTimestamp(),
                "command" to mapOf("schema_version" to 1, "command_id" to id, "device_id" to entry.deviceId,
                    "issued_at" to issued, "expires_at" to issued + 100, "target_local_date" to "2026-12-30",
                    "type" to "GRANT_MINUTES", "payload" to mapOf("minutes" to 30)))))
            return id
        }
        val cmd = command(a)
        val cmd2 = command(b)
        val candidate = await(first.fetchServerCandidate(a, cmd))
        assertEquals(admin.uid, candidate.envelope.claimedCreatorUid)
        assertEquals(a.deviceId, candidate.envelope.command.deviceId)
        assertEquals(DailyCommand.Type.GRANT_MINUTES, candidate.envelope.command.type)
        assertEquals(Integer.valueOf(30), candidate.envelope.command.minutes)
        assertEquals(b.deviceId, await(second.fetchServerCandidate(b, cmd2)).envelope.command.deviceId)
        failTask(second.fetchServerCandidate(b, cmd))
        // Passing an association for another UID must fail before making a query.
        try {
            first.fetchServerCandidate(b, cmd2)
            fail("Wrong TV identity was accepted")
        } catch (_: IllegalStateException) { }

        await(family.collection("members").document(admin.uid).update("active", false))
        failTask(first.fetchServerCandidate(a, cmd))
        await(family.collection("members").document(admin.uid).update("active", true))
        await(family.collection("devices").document(a.tvUid).update("active", false))
        failTask(first.fetchServerCandidate(a, cmd))
        failTask(first.enrollAfterVerifiedLocalPairing(a))
        assertEquals(cmd2, await(second.fetchServerCandidate(b, cmd2)).envelope.command.commandId)
    }
}
