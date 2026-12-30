# Android TV Firebase SDK — development gate B

## Firebase Console (Spark)
- Project display name/ID selected by owner: nhac-con-multi-tv. The user registered Android package `vn.nhaccon.multitv.tv`; downloaded client config has been verified for exact package and stored only in ignored local workspace, not committed.
- Console setup completed on 30/12/2026: Spark, one Firestore **Standard** database ID `(default)`, Singapore `asia-southeast1`, **production / locked** starting rules. No Billing/Blaze/Functions, TTL/PITR or scheduled backups. Do not switch to open/test mode.
- Security > Authentication > Sign-in method: Email/Password and Anonymous are Enabled (verified in Console). Parent email verification is required by staged Rules; TV uses a separate anonymous UID. Google Sign-In can be configured later once release key fingerprint and parent flow are ready. Do not use SMS.
- Do NOT deploy app rules to real project before persistence, local pairing/consent, authorization, retention/delete and end-to-end gate. Do not add service-account credentials. See [Spark ADR](FIREBASE_SPARK.md).

Official docs:
- https://firebase.google.com/docs/firestore/quickstart
- https://firebase.google.com/docs/firestore/locations
- https://firebase.google.com/docs/auth/android/anonymous-auth
- https://firebase.google.com/docs/auth/android/password-auth
- https://firebase.google.com/docs/projects/multiprojects

## Private local configuration and build

The `firebaseDebug` development variant isolates SDK dependencies and network permission. Existing `debug` and `release` remain offline builds. Do not install both variants together (same package/signature considerations); neither production nor a completed Admin app is implied. No local user data migration or GuardService changes in this gate.

1. On a trusted local machine (JDK 17 + Android SDK 35), copy a Google client config matching the application ID to:

   `apps/tv-android/app/src/firebaseDebug/assets/google-services.json`

   The file is ignored by Git, as are service-account credentials. The config is non-admin client metadata but identifies the user's real Firebase project; **do not include it in Public repo, artifacts, diagnostic logs, screenshots or CI secrets**. A locally built APK with this asset is for private/internal test only.
2. From the TV app directory:

   ```sh
   ./gradlew testDebugUnitTest lintDebug assembleDebug
   ./gradlew testFirebaseDebugUnitTest lintFirebaseDebug assembleFirebaseDebug
   ```

   For the current development gate the second command builds SDK code without requiring any real client config. Missing/malformed config fails closed if explicitly opening the bridge. Public CI proves the bridge compiles without config and the normal debug APK has no INTERNET permission.
3. Named FirebaseApp is initialized **manually** from validated FirebaseOptions only when the future locally-approved pairing workflow calls it (the SDK's startup provider is removed). No Analytics, FCM, auth sign-in on boot, command listener or automatic enrollment. `firebaseDebug` is a developer-only variant, not a release or network-enabled user UI.

## Development API
- `TvFirebaseConfig`: strict package/client selection and project/sender/app ID validation; rejects service accounts, missing/duplicate client, unusable key; avoids exposing config values on errors.
- `TvFirebaseBridge.open`: explicitly named app, memory-only Firestore cache; no automatic default app. SDK auth/firestore dependencies isolated. Existing runtime never calls the bridge.
- `obtainAnonymousTvUid`: explicit action, maintains existing anonymous UID, coalesces in-flight sign-in; no parent credentials. Future persistent trusted local registry must store approved UID and reject silent UID changes.
- `enrollAfterVerifiedLocalPairing`: typed values obtained after local confirmation; uses online Firestore transaction to read matching short-lived offer and create immutable TV binding and family device doc atomically. If already bound to the exact active TV, returns false (idempotent). Rules authority prevents invalid/revoked enrollment.
- `fetchServerCandidate`: checks TV Firebase identity, active immutable binding and device document, reads command exclusively from server, rejects cache/pending values, parses shared DailyWireCodec and rechecks active membership (owner creation already checked by Rules). A candidate is **not** an execution authorization: runtime must use local verified controller mapping and transactional processor with date/TTL.
- Close terminates Firestore and deletes named app object; future consent workflow must stop pending operations before closing. No sign-out on close (preserve TV UID). No write to Store/GuardService, no command execution, no receipt upload until durable state/ACK gate.

Pending: secure pairing/credential registry (#9), local SQLite persistence integration (#8), UI consent and lifecycle, queue listener/pagination and budget/backoff, durable receipt/snapshot publication, real Android SDK emulator/TV tests, app Admin Flutter. Production connection has now passed a read-only REST smoke probe; no production app data, Rules deployment, enrollment, valid command execution, Android device test or Admin Mobile integration is implied. See [evidence](FIREBASE_PRODUCTION_SMOKE.md).

## Android SDK emulator integration (development gate C)

The optional `-PfirebaseEmulatorTests` creates a separate app ID
`vn.nhaccon.multitv.tv.emulator`, with hard-coded synthetic demo-project options
and both SDK endpoints pointing to Android emulator host loopback (10.0.2.2).
The production config reader is disabled in that variant; no real config asset
is shared. Normal debug/release and firebaseDebug do not permit this emulator
entrypoint. Cleartext network security exception is scoped to that emulator
address only.

On a private Android API 30 emulator and SDK 35 build machine, start both Firebase
emulators via the pinned Node tools (Java 21). From `infra/firebase`:

```sh
npm ci --no-audit --no-fund
./node_modules/.bin/firebase emulators:exec --only auth,firestore --project demo-nhac-con-multi-tv   'cd ../../apps/tv-android && ./gradlew -PfirebaseEmulatorTests connectedFirebaseEmulatorAndroidTest --no-daemon'
```

The instrumented test creates verified owner/admin fixtures via Auth Emulator,
obtains separate TV UIDs via the real Android bridge, rejects enrollment without
an offer, enrolls two TVs via transactions, replays an enrollment idempotently,
fetches a typed server-only command, rejects cross-TV lookups, and checks revoked
membership and TV. No actual local QR confirmation, Store mutation or receipt is
performed; all fixture users/docs are discarded when the emulators stop. CI
runs this separately (no live project, no emulator APK published). See
`.github/workflows/android-firebase-emulator.yml`. The Android API 30 test ran and passed (one instrumented test, covering all
scenarios) in [CI 52705465422](https://github.com/SangVuxx/nhac-con-multi-tv/actions/runs/52705465422); #13 merged. Local workspace does not have Android SDK or an emulator.
