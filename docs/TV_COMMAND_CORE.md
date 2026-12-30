# TV-02: date-scoped command core

## Scope (development branch)
- 5 date-scoped actions: GRANT_MINUTES, FREE_TODAY, SET_MANUAL_LOCK, RESET_TODAY, END_BREAK.
- Typed v1 UUID, target-date, time bounds and payload validation. TTL max 120 seconds; future skew max 30.
- Authenticate transport **before** constructing actor ID; authorize against the TV's trusted controller registry inside the transaction.
- Each TV identifies itself independently. Same command ID + same actor + same typed fingerprint returns the original receipt, including if retransmitted over a different transport or after expiry.
- A different authorized controller cannot retrieve another controller's receipt; revoke checked before replay. Wrong-day command never modifies another day's quota. State and receipt commit together under `Store.transaction`.
- Preserve upstream Store.grant over-consumed-time behavior, RESET_TODAY only changes usage, FREE_TODAY doesn't clear manual lock, END_BREAK clears all session tracking fields.
- Fail closed on impossible bonus overflow/corrupted date or state; no acknowledgement on transaction failure.
- 19 local JVM tests exercise the gate with a transaction adapter; existing Python contract tests remain.

## Persistence integration gate
The port is intentionally not wired to `Store.kt`: a separate transaction adapter must share actual persisted policy/usage/receipts with local edits and GuardService counting. An independent receipt table with mutations in SharedPreferences would allow double grants after process death and is not acceptable. Plan:
1. Document/verify original SharedPreferences key types and migration.
2. Implement a transactional data store with migration, fault recovery and serialized writes, retaining original daily quota logic and local UX.
3. Add adapter, real restart tests, conflict tests and rollback evidence.
4. Implement strict wire decoder, revisioned policy/app selection and status snapshots. Validate payload against device app catalog and exclude protected app IDs.
5. Add mDNS/TLS pairing, per-controller credentials, user-on-TV confirmation and auth before exposing mutating commands.

No internet/overlay/device-admin changes in this slice. No production API, APK release, or live TV management claimed.
