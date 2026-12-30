package vn.nhaccon.multitv.tv.cloud

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import com.google.firebase.firestore.Source
import vn.nhaccon.multitv.tv.BuildConfig
import vn.nhaccon.multitv.tv.control.DailyWireCodec
import java.util.UUID

/**
 * Internal development-only Android SDK boundary. There is deliberately NO
 * caller in MainActivity, GuardService or SettingsActivity. Future activation
 * requires authenticated parent consent / local pairing, persistent registry
 * and the transactional TV command processor.
 */
internal class TvFirebaseBridge private constructor(
    private val app: FirebaseApp,
    private val auth: FirebaseAuth,
    private val db: FirebaseFirestore,
) {
    @Volatile private var closed = false
    private var identityTask: Task<String>? = null

    companion object {
        private const val APP_NAME = "nhac-con-cloud-tv"
        private const val CONFIG_FILE = "google-services.json"

        // No automatic FirebaseInitProvider, listener, sign-in or boot trigger.
        // Call only from a locally approved development/enrollment flow.
        @Synchronized
        fun open(context: Context): TvFirebaseBridge {
            check(!BuildConfig.FIREBASE_EMULATOR_TEST) { "Production config unavailable in test variant" }
            val appContext = context.applicationContext
            val raw = appContext.assets.open(CONFIG_FILE).bufferedReader(Charsets.UTF_8).use {
                val buffer = CharArray(128 * 1024 + 1)
                var offset = 0
                while (offset < buffer.size) {
                    val n = it.read(buffer, offset, buffer.size - offset)
                    if (n < 0) break
                    offset += n
                }
                require(offset < buffer.size) { "Firebase configuration too large" }
                String(buffer, 0, offset)
            }
            val config = TvFirebaseConfig.parse(raw, appContext.packageName)
            val options = FirebaseOptions.Builder()
                .setProjectId(config.projectId).setApplicationId(config.googleAppId)
                .setApiKey(config.apiKey).setGcmSenderId(config.senderId)
                .build()
            return initialize(appContext, options, APP_NAME)
        }

        // Only an explicitly enabled, separately named emulator APK has this gate.
        // The only project/options are synthetic; all SDK services are routed to
        // the emulator's host loopback BEFORE signing in or performing any reads.
        @Synchronized
        internal fun openForEmulatorTest(context: Context): TvFirebaseBridge {
            check(BuildConfig.FIREBASE_EMULATOR_TEST &&
                context.packageName == "vn.nhaccon.multitv.tv.emulator") { "Emulator-only build required" }
            val options = FirebaseOptions.Builder()
                .setProjectId("demo-nhac-con-multi-tv")
                .setApplicationId("1:1234567890:android:deadbeef")
                .setApiKey("demo-test-only")
                .build()
            return initialize(context.applicationContext, options, "tv-test-" + UUID.randomUUID(), true)
        }

        private fun initialize(
            appContext: Context, options: FirebaseOptions, appName: String, emulator: Boolean = false
        ): TvFirebaseBridge {
            // Fail rather than silently attach to another active session/project.
            check(FirebaseApp.getApps(appContext).none { it.name == appName }) {
                "Cloud bridge already open"
            }
            val firebaseApp = FirebaseApp.initializeApp(appContext, options, appName)
            try {
                val auth = FirebaseAuth.getInstance(firebaseApp)
                val db = FirebaseFirestore.getInstance(firebaseApp)
                db.firestoreSettings = FirebaseFirestoreSettings.Builder(db.firestoreSettings)
                    .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
                    .build()
                if (emulator) {
                    auth.useEmulator("10.0.2.2", 9099)
                    db.useEmulator("10.0.2.2", 8080)
                }
                return TvFirebaseBridge(firebaseApp, auth, db)
            } catch (failure: Exception) {
                firebaseApp.delete()
                throw failure
            }
        }
    }

    /**
     * Explicit enrollment operation. An existing anonymous identity is retained;
     * an invalid/revoked identity is NOT silently replaced. Never accepts parent
     * credentials. UID is not proof of local pairing.
     */
    @Synchronized
    fun obtainAnonymousTvUid(): Task<String> {
        ensureOpen()
        identityTask?.takeIf { !it.isComplete }?.let { return it }
        val existing = auth.currentUser
        if (existing != null) {
            check(existing.isAnonymous) { "TV identity must be anonymous" }
            return existing.getIdToken(true).continueWith { task ->
                task.result
                requireAnonymous(existing.uid)
                existing.uid
            }.also { identityTask = it }
        }
        return auth.signInAnonymously().continueWith { task ->
            val user = checkNotNull(task.result.user)
            requireAnonymous(user.uid)
            user.uid
        }.also { identityTask = it }
    }

    /** Values exchanged only after verified local QR pairing/parent approval.
     * This type validates values, NOT proof of authorization; the UI/registry
     * integration must establish that proof before calling this development bridge.
     */
    internal data class Association(
        val familyUid: String,
        val tvUid: String,
        val deviceId: String,
        val displayName: String,
    ) {
        init {
            require(familyUid.matches(Regex("[A-Za-z0-9_-]{1,128}")))
            require(tvUid.matches(Regex("[A-Za-z0-9_-]{1,128}")) && tvUid != familyUid)
            require(canonicalUuid(deviceId))
            require(displayName.isNotBlank() && displayName.length <= 80)
        }
    }

    /** Read-only proof of successful server fetch, not a local execution grant.
     * The caller must map claimedCreatorUid to an already authorized controller
     * and pass the typed command to the durable processor. No direct Store writes.
     */
    internal data class ServerCandidate(
        val association: Association,
        val envelope: DailyWireCodec.CloudEnvelope,
    )

    /**
     * TV accepts the owner's precise offer in an ONLINE Firestore transaction,
     * atomically creating binding + TV document. Offline transactions fail (no
     * queued enrollment). Re-enrollment with a changed/disabled UID fails closed.
     */
    fun enrollAfterVerifiedLocalPairing(a: Association): Task<Boolean> {
        requireAnonymous(a.tvUid)
        return db.runTransaction { tx ->
            requireAnonymous(a.tvUid)
            val binding = tx.get(binding(a))
            if (binding.exists()) {
                validateBinding(binding, a)
                val device = tx.get(device(a))
                validateDevice(device, a)
                false // idempotent, already bound to this active TV
            } else {
                checkFresh(binding)
                val offer = tx.get(family(a).collection("enrollments").document(a.tvUid))
                checkFresh(offer)
                check(offer.exists() && offer.getString("device_id") == a.deviceId) { "No matching enrollment offer" }
                val deadline = checkNotNull(offer.getTimestamp("expires_at"))
                check(deadline.compareTo(Timestamp.now()) > 0) { "Enrollment offer expired" }
                tx.set(binding(a), mapOf("family_uid" to a.familyUid, "device_id" to a.deviceId))
                tx.set(device(a), mapOf(
                    "device_id" to a.deviceId, "name" to a.displayName, "active" to true,
                    "created_at" to FieldValue.serverTimestamp(),
                ))
                true
            }
        }
    }

    /** Server-only command lookup with live binding, active TV and membership.
     * Returns at most one candidate; cannot execute any commands or write receipts.
     * A revoked/deleted membership, offline/cached result or local identity change
     * causes the Task to fail. A revocation racing a later commit still needs a
     * runtime-local authorization check.
     */
    fun fetchServerCandidate(a: Association, commandId: String): Task<ServerCandidate> {
        requireAnonymous(a.tvUid)
        require(canonicalUuid(commandId)) { "Invalid command ID" }
        return binding(a).get(Source.SERVER).continueWithTask { result ->
            requireAnonymous(a.tvUid)
            validateBinding(result.result, a)
            device(a).get(Source.SERVER)
        }.continueWithTask { result ->
            requireAnonymous(a.tvUid)
            validateDevice(result.result, a)
            device(a).collection("commands").document(commandId).get(Source.SERVER)
        }.continueWithTask { result ->
            requireAnonymous(a.tvUid)
            val snapshot = result.result
            checkFresh(snapshot)
            check(snapshot.exists() && snapshot.getTimestamp("created_at") != null) { "Command missing" }
            val data = checkNotNull(snapshot.data)
            val decoded = DailyWireCodec.decodeCloud(a.deviceId, commandId, data)
            val candidate = ServerCandidate(a, decoded)
            val actor = decoded.claimedCreatorUid
            if (actor == a.familyUid) {
                // Rules verified parent owner on creation; no member doc for owner.
                Tasks.forResult(candidate)
            } else {
                family(a).collection("members").document(actor).get(Source.SERVER)
                    .continueWith { member ->
                        requireAnonymous(a.tvUid)
                        val doc = member.result
                        checkFresh(doc)
                        check(doc.exists() && doc.getString("role") == "admin"
                            && doc.getBoolean("active") == true) { "Cloud member not active" }
                        candidate
                    }
            }
        }
    }

    private fun ensureOpen() = check(!closed) { "Cloud bridge closed" }

    private fun requireAnonymous(uid: String) {
        ensureOpen()
        val user = auth.currentUser
        check(user != null && user.isAnonymous && user.uid == uid) { "Wrong TV Firebase identity" }
    }

    private fun family(a: Association) = db.collection("families").document(a.familyUid)
    private fun binding(a: Association) = db.collection("tvBindings").document(a.tvUid)
    private fun device(a: Association): DocumentReference = family(a).collection("devices").document(a.tvUid)

    private fun validateBinding(doc: DocumentSnapshot, a: Association) {
        checkFresh(doc)
        check(doc.exists() && doc.getString("family_uid") == a.familyUid &&
            doc.getString("device_id") == a.deviceId) { "Wrong cloud binding" }
    }

    private fun validateDevice(doc: DocumentSnapshot, a: Association) {
        checkFresh(doc)
        check(doc.exists() && doc.getString("device_id") == a.deviceId &&
            doc.getBoolean("active") == true) { "TV binding inactive" }
    }

    @Synchronized
    fun close(): Task<Void> {
        ensureOpen()
        closed = true
        // No persistent cache, no mutation listener, no automatic sign-out
        // (anonymous UID is needed for same-device identity on next approved open).
        return db.terminate().continueWith<Void> { task ->
            try {
                task.result
            } finally {
                app.delete()
            }
            null
        }
    }
}

internal fun checkFresh(doc: DocumentSnapshot) {
    check(!doc.metadata.isFromCache && !doc.metadata.hasPendingWrites()) { "Server-confirmed document required" }
}

internal fun canonicalUuid(value: String): Boolean =
    try {
        value.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) &&
            UUID.fromString(value).toString() == value
    } catch (_: IllegalArgumentException) {
        false
    }
