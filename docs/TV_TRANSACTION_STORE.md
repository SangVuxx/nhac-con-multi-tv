# TV-02 draft: durable Android transaction adapter

The SQLite adapter and Android instrumentation tests are a preparation step. **Integration is opt-in in a separate development APK only; normal debug/release (including firebaseDebug) retain legacy SharedPreferences.** No data migration runs in the existing app until actual TV parity and latency tests are verified.

## Design

- Typed key/value data preserves the legacy SharedPreferences keys and values. The first transactional open imports all legacy entries with a marker in the same transaction. The original prefs are left intact. Reopening never silently reimports stale values.
- An in-process singleton and serialized transactions keep a cached immutable state. Cache updates only after successful SQLite commit; on failure, invalidate and reload persistent state. Commands use the same database transaction for state and command receipt. Date, lease and auth checks remain in the JVM command gate.
- A policy revision increments once for actual policy key changes; usage updates do not bump revision. Date-scoped actions preserve other dates and settings.
- No default registered controller, network endpoint or Internet permission. Pairing code must authenticate and register a controller on TV first. For integration, queue authenticated actions on the same TV main-thread serialization context as local Store methods to prevent stale read-modify-write. Never let the socket worker directly write state.

## Tests

Instrumented Android tests: legacy migration types and one-time marker, policy revision, duplicate grant after DB close/reopen, forced receipt failure rollback, no default auth + revoke, reset preservation and preserving prior-day manual date. Build via `./gradlew assembleDebugAndroidTest`; execute on the target/emulator with `./gradlew connectedDebugAndroidTest`.

The local JVM tests do not execute SQLite Android. CI compiles the test APK and an emulator workflow attempts instrumented execution (results must be checked). Do not activate the new store or declare TV-02 complete until instrumentation runs and local GuardService/Settings parity and write latency are validated. Migration/rollback once activated will need careful documentation; old prefs cannot be treated as live state after migration.

## Store runtime integration (isolated build)

`StorePreferences` gives all existing Store consumers (Dashboard, Settings,
GuardService, LockActivity) the same typed preferences API and preserves the
legacy namespace in baseline builds. The opt-in `transactionDebug` build
(`-PtransactionalStoreTests`, separate application ID
`vn.nhaccon.multitv.tv.transaction`) selects one SQLite singleton for Store and
future remote daily commands, with no fallback to stale legacy data. Local UI
and service writes and command transaction calls are required to run on the TV
main thread, preventing overlap between their read-modify-write operations.

```sh
cd apps/tv-android
./gradlew -PtransactionalStoreTests connectedTransactionDebugAndroidTest
```

CI contains the prior persistence instrumentation tests plus legacy-vs-SQLite
Store parity, local grant/usage/lock/reset and durable duplicate command
behavior, revoked controller, and variant selection tests. This is a
development gate, not a TV field trial. UI/GuardService calls are unchanged;
access setup and audio recovery have separate legacy namespaces because they
are not part of policy/usage state. No controller is registered in runtime,
no socket or Firebase call, no remote ACK. No changes to baseline app package
or runtime data. Test APK and latency on physical TV are still required.
